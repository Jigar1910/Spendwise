package com.jigss.spendwise

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.Preferences
import com.jigss.spendwise.data.AppDatabase
import com.jigss.spendwise.data.DetectedPayment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.roundToLong

// Set when the person taps our alert, so the app opens on the Notifications page
object OpenRequest {
    const val EXTRA = "open_payments"
    var payments by mutableStateOf(false)

    // The + button of the home screen widget
    const val EXTRA_ADD = "open_add"
    var add by mutableStateOf(false)
}

// ---------------- saved list of found payments ----------------

object PaymentStore {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)

    // Goes up after every change, so an open screen knows it has to refresh
    val changes = MutableStateFlow(0)

    suspend fun waiting(context: Context): List<DetectedPayment> = withContext(thread) {
        AppDatabase.get(context).detectedPaymentDao().waiting()
    }

    // True when it is new, false when this payment was already seen
    suspend fun add(
        context: Context,
        p: ParsedPayment,
        message: String,
        sender: String,
        trusted: Boolean,
        dateMillis: Long
    ): Boolean = withContext(thread) {
        val row = AppDatabase.get(context).detectedPaymentDao().add(
            DetectedPayment(
                ref = p.ref,
                amountPaise = (p.amount * 100).roundToLong(),
                isIncome = p.isIncome,
                payee = p.payee,
                account = p.account,
                message = maskMessage(message.trim()),
                sender = sender,
                trusted = trusted,
                dateMillis = dateMillis,
                handled = false
            )
        )
        if (row != -1L) changes.value += 1
        row != -1L
    }

    // Hides private details in messages that were saved before
    suspend fun maskOld(context: Context) = withContext(thread) {
        val dao = AppDatabase.get(context).detectedPaymentDao()
        dao.waiting().forEach { dao.setMessage(it.ref, maskMessage(it.message)) }
    }

    // The payment, or null when it was already answered
    suspend fun find(context: Context, ref: String): DetectedPayment? = withContext(thread) {
        AppDatabase.get(context).detectedPaymentDao().waitingOne(ref).firstOrNull()
    }

    suspend fun markHandledNow(context: Context, ref: String) {
        withContext(thread) { AppDatabase.get(context).detectedPaymentDao().markHandled(ref) }
        changes.value += 1
    }

    fun markHandled(context: Context, ref: String) {
        val app = context.applicationContext
        // Answered inside the app, so the alert is not needed any more
        PaymentAlerts.cancel(app, ref)
        scope.launch {
            try {
                AppDatabase.get(app).detectedPaymentDao().markHandled(ref)
            } catch (e: Exception) {
                Log.e("Spendwise", "Could not update a found payment", e)
            }
            changes.value += 1
        }
    }

    suspend fun clear(context: Context) = withContext(thread) {
        AppDatabase.get(context).detectedPaymentDao().deleteAll()
        changes.value += 1
    }
}

// Both SMS permissions are given together, in one question
val SMS_PERMISSIONS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)

fun isDetectionOn(context: Context): Boolean = SMS_PERMISSIONS.all {
    context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
}

// ---------------- notes for the "Check detection" page ----------------

// Only remembers when a message came and what happened to it, never the message itself
object DetectionLog {
    private fun file(context: Context) =
        context.applicationContext.getSharedPreferences("detection_log", Context.MODE_PRIVATE)

    fun write(context: Context, what: String) {
        file(context).edit()
            .putLong("time", System.currentTimeMillis())
            .putString("what", what)
            .apply()
    }

    fun read(context: Context): Pair<Long, String> =
        file(context).getLong("time", 0L) to file(context).getString("what", "").orEmpty()

    fun lastCheck(context: Context): Long = file(context).getLong("last_check", 0L)

    fun setLastCheck(context: Context, time: Long) {
        file(context).edit().putLong("last_check", time).apply()
    }
}

// ---------------- our own alert ----------------

object PaymentAlerts {
    private const val CHANNEL = "payments_found"

    fun cancel(context: Context, tag: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(tag, 1)
    }

    // askRef: the payment that the Yes and No buttons answer. Without it there are no buttons.
    // note: a short message that goes away by itself.
    fun show(
        context: Context,
        tag: String,
        title: String,
        text: String,
        askRef: String? = null,
        note: Boolean = false
    ): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Payments found", NotificationManager.IMPORTANCE_HIGH)
        )

        val open = Intent(context, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            .putExtra(OpenRequest.EXTRA, !note)

        // Shown on the lock screen when the phone is set to hide private alerts
        val lockScreen = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("Payment found")
            .build()

        val alert = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, if (note) 1 else 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreen)

        if (askRef != null) {
            alert.addAction(button(context, "Yes, add it", AlertAnswer.YES, askRef))
            alert.addAction(button(context, "No", AlertAnswer.NO, askRef))
        }
        if (note) alert.setOnlyAlertOnce(true).setTimeoutAfter(6_000)

        manager.notify(tag, 1, alert.build())
        return true
    }

    private fun button(
        context: Context,
        label: String,
        answer: String,
        ref: String
    ): Notification.Action {
        val intent = Intent(context, AlertAnswer::class.java)
            .setAction(answer)
            // Makes the buttons of every payment different from each other
            .setData(Uri.fromParts("payment", ref, null))
        val press = PendingIntent.getBroadcast(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val action = Notification.Action.Builder(null as Icon?, label, press)
        // On a locked phone, Android asks to unlock first
        if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true)
        return action.build()
    }
}

// ---------------- reads bank messages ----------------

object SmsReader {
    private const val HOUR = 3_600_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Saves the payment if there is one. Returns it only when it is new.
    suspend fun handle(
        context: Context,
        sender: String,
        text: String,
        time: Long
    ): ParsedPayment? {
        val payment = PaymentParser.parse(text) ?: return null
        val check = PaymentParser.checkSender(sender)
        if (check == SenderCheck.FAKE) {
            DetectionLog.write(
                context,
                "A payment message came from an ordinary phone number. It was ignored as fake."
            )
            return null
        }
        // Shops also write "refund credited to your account". The bank sends its own message for that.
        if (check != SenderCheck.BANK && !payment.clear) return null

        // Banks do add links sometimes, but from an unknown sender it is a common trick
        if (payment.hasLink && check != SenderCheck.BANK) {
            DetectionLog.write(
                context,
                "A payment message with a link came from an unknown sender. It was ignored as fake."
            )
            return null
        }
        val isNew = PaymentStore.add(
            context = context,
            p = payment,
            message = text,
            sender = sender,
            trusted = check == SenderCheck.BANK,
            // The bank writes no AM or PM, so the arrival time is more reliable
            dateMillis = time
        )
        return if (isNew) payment else null
    }

    // Looks for messages that came while the phone had stopped Spendwise.
    // Runs each time the app opens.
    fun catchUp(context: Context) {
        val app = context.applicationContext
        if (!isDetectionOn(app)) return
        scope.launch {
            val now = System.currentTimeMillis()
            val last = DetectionLog.lastCheck(app)
            // The first time, only the last 24 hours are checked
            val since = if (last == 0L) now - 24 * HOUR else last - HOUR
            if (checkSince(app, since) != null) DetectionLog.setLastCheck(app, now)
        }
    }

    // Returns how many new payments were found, or null when messages could not be read
    suspend fun checkLastDay(context: Context): Int? = withContext(Dispatchers.IO) {
        checkSince(context.applicationContext, System.currentTimeMillis() - 24 * HOUR)
    }

    private suspend fun checkSince(context: Context, since: Long): Int? {
        if (!isDetectionOn(context)) return null
        return try {
            val messages = mutableListOf<Triple<String, String, Long>>()
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} > ?",
                arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    messages.add(
                        Triple(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getLong(2))
                    )
                }
            }
            messages.count { (sender, text, time) -> handle(context, sender, text, time) != null }
        } catch (e: Exception) {
            Log.w("Spendwise", "Could not read messages", e)
            null
        }
    }

    // trusted: false when the message did not come from a known bank sender
    suspend fun alertFor(
        context: Context,
        p: ParsedPayment,
        message: String = "",
        trusted: Boolean = true
    ): Boolean {
        // On a locked phone, anyone nearby can read the alert, so it shows no details
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            return PaymentAlerts.show(
                context = context,
                tag = p.ref,
                title = "Payment found",
                text = "Open Spendwise to check it."
            )
        }

        // It could be fake, so it cannot be added with one press. The app shows a warning with it.
        if (!trusted) {
            return PaymentAlerts.show(
                context = context,
                tag = p.ref,
                title = "Payment message from an unknown sender",
                text = "It could be fake. Open Spendwise to check it."
            )
        }

        // With a privacy PIN, the alert does not show the amount
        val hideAmount = !context.dataStore.data.first()[PIN_HASH_KEY].isNullOrBlank()
        val amount = if (hideAmount) "" else amountLabel(p.amount) + " "
        val who = SavedNames.nameFor(context, p.payee).ifBlank { p.payee }

        if (isCashWithdrawal(message, p.isIncome)) {
            return PaymentAlerts.show(
                context = context,
                tag = p.ref,
                title = (amount + "cash withdrawn").replaceFirstChar { it.uppercase() },
                text = "Add it to your cash in Spendwise?",
                askRef = p.ref
            )
        }

        return PaymentAlerts.show(
            context = context,
            tag = p.ref,
            title = (amount + if (p.isIncome) "money received" else "payment found")
                .replaceFirstChar { it.uppercase() },
            text = if (p.isIncome || who.isBlank()) "Add it to Spendwise?"
            else "To $who. Add it to Spendwise?",
            askRef = p.ref
        )
    }
}

// ---------------- Yes and No in the alert ----------------

// Names and categories you gave before, read from the saved settings
object SavedNames {
    private suspend fun read(context: Context, key: Preferences.Key<String>): Map<String, String> =
        context.dataStore.data.first()[key].orEmpty().split("\n").mapNotNull { row ->
            val p = row.split("|||", limit = 2)
            if (p.size == 2) p[0] to p[1] else null
        }.toMap()

    suspend fun nameFor(context: Context, payee: String): String =
        read(context, MERCHANT_NAMES_KEY)[payee] ?: PaymentParser.niceName(payee)

    // Empty when no category fits, the same as in the app
    suspend fun categoryFor(context: Context, payee: String, name: String): String =
        read(context, MERCHANT_RULES_KEY)[payee]
            ?: categoryOf(name.ifBlank { payee }).takeIf { it != "Others" }
            ?: ""
}

// Runs when Yes or No is pressed in the alert, even when the app is closed
class AlertAnswer : BroadcastReceiver() {
    companion object {
        const val YES = "com.jigss.spendwise.PAYMENT_YES"
        const val NO = "com.jigss.spendwise.PAYMENT_NO"

        // One answer at a time, so a double press cannot add a payment twice
        private val oneAtATime = Mutex()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val ref = intent.data?.schemeSpecificPart ?: return
        val yes = when (intent.action) {
            YES -> true
            NO -> false
            else -> return
        }
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                oneAtATime.withLock { answer(app, ref, yes) }
            } catch (e: Exception) {
                Log.e("Spendwise", "Could not save the answer", e)
                PaymentAlerts.show(
                    app, ref, "Could not save this payment", "Open Spendwise and answer it there."
                )
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun answer(app: Context, ref: String, yes: Boolean) {
        val p = PaymentStore.find(app, ref)
        if (p == null || !yes) {
            if (p != null) PaymentStore.markHandledNow(app, ref)
            PaymentAlerts.cancel(app, ref)
            return
        }

        if (isCashWithdrawal(p.message, p.isIncome)) {
            CashStore.add(app, p.amountPaise, "From ATM", p.dateMillis)
            PaymentStore.markHandledNow(app, ref)
            PaymentAlerts.show(app, ref, "Added to your cash", "It is not counted as spending.", note = true)
            return
        }

        val name = SavedNames.nameFor(app, p.payee)
        val title = if (p.isIncome) name.ifBlank { "Money received" }
        else name.ifBlank { p.payee.ifBlank { "Unknown payment" } }
        val category = if (p.isIncome) "Income" else SavedNames.categoryFor(app, p.payee, name)

        TransactionStore.saveFromAlert(
            app,
            ExpenseTransaction(
                title = title,
                amount = amountLabel(p.amountPaise / 100.0),
                isUserAdded = true,
                category = category,
                isIncome = p.isIncome,
                time = timeLabel(p.dateMillis),
                message = p.message,
                id = TransactionStore.newId(),
                dateMillis = p.dateMillis
            )
        )
        PaymentStore.markHandledNow(app, ref)
        PaymentAlerts.show(
            app, ref, "Added to Spendwise",
            if (category.isBlank() || p.isIncome) title else "$title, in $category",
            note = true
        )
    }
}

// Android calls this when a new SMS arrives, even when the app is closed
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = parts.firstOrNull()?.displayOriginatingAddress ?: return
        // A long SMS comes in several parts
        val text = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val app = context.applicationContext

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val isBank = PaymentParser.checkSender(sender) == SenderCheck.BANK
                val isPayment = PaymentParser.parse(text) != null
                val found = SmsReader.handle(app, sender, text, System.currentTimeMillis())
                if (found != null) {
                    val shown = SmsReader.alertFor(app, found, text, trusted = isBank)
                    DetectionLog.write(
                        app,
                        if (shown) "A payment was found and an alert was sent."
                        else "A payment was found, but alerts are blocked for Spendwise."
                    )
                } else if (isBank && !isPayment) {
                    DetectionLog.write(
                        app,
                        "A bank message came, but it was not a payment Spendwise knows."
                    )
                }
            } catch (e: Exception) {
                Log.e("Spendwise", "Could not handle a message", e)
                DetectionLog.write(app, "A message came, but it could not be saved.")
            } finally {
                pending.finish()
            }
        }
    }
}