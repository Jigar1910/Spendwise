package com.jigss.spendwise

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.jigss.spendwise.data.AppDatabase
import com.jigss.spendwise.data.TransactionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToLong

// ---------------- hiding private details in a bank message ----------------

private const val DOTS = "\u2022\u2022\u2022\u2022"

private val balanceStart = """(?:bal(?:ance)?\b|\bavl\w*|\bavail\w*|\blimit\b|\blmt\b)"""

// "Avl Bal Rs.8,250"
private val balanceNumber = Regex(
    """($balanceStart[^\d\n\u2022]{0,25}?)(?![\d,]*[-/:]\d)(\d[\d,]*(?:\.\d+)?)""",
    RegexOption.IGNORE_CASE
)

// "Avl Bal as on 24-12-26 Rs.8,250"
private val balanceAfterDate = Regex(
    """($balanceStart[^\n\u2022]{0,60}?(?:\brs\.?|\binr|\u20B9)\s*:?\s*)(\d[\d,]*(?:\.\d+)?)""",
    RegexOption.IGNORE_CASE
)
private val upiId = Regex("""([A-Za-z0-9._-]{2})[A-Za-z0-9._-]*@([A-Za-z]{2,})""")
private val cardNumber = Regex("""\d{4}(?:[ -]\d{4}){2,}""")
private val longNumber = Regex("""[Xx*]*\d{6,}""")
private val paymentWord = Regex("""debited|credited""", RegexOption.IGNORE_CASE)
private val moneyBefore = Regex("""(?:rs\.?|inr|\u20B9)\s*:?\s*$""", RegexOption.IGNORE_CASE)

// Hides the balance, and all but the last 4 digits of account, card and reference numbers.
// The amount of the payment stays. Running it twice changes nothing more.
internal fun maskMessage(text: String): String {
    // "Wallet balance is debited for INR 250" is the payment, not the balance
    fun hide(m: MatchResult): String =
        if (paymentWord.containsMatchIn(m.groupValues[1])) m.value
        else m.groupValues[1] + DOTS

    var s = balanceNumber.replace(text) { hide(it) }
    s = balanceAfterDate.replace(s) { hide(it) }
    s = upiId.replace(s) { it.groupValues[1] + DOTS + "@" + it.groupValues[2] }
    s = cardNumber.replace(s) { DOTS + it.value.takeLast(4) }
    val source = s
    return longNumber.replace(source) {
        val before = source.substring(maxOf(0, it.range.first - 8), it.range.first)
        if (moneyBefore.containsMatchIn(before)) it.value else DOTS + it.value.takeLast(4)
    }
}

// ---------------- changing between the app's transaction and the saved row ----------------

fun timeLabel(ms: Long): String =
    SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(ms))

internal fun toEntity(t: ExpenseTransaction): TransactionEntity = TransactionEntity(
    id = t.id,
    title = t.title,
    amountPaise = (amountToDouble(t.amount) * 100).roundToLong(),
    category = t.category,
    isIncome = t.isIncome,
    isUserAdded = t.isUserAdded,
    dateMillis = t.dateMillis.takeIf { it > 0 },
    message = maskMessage(t.message),
    note = t.note,
    photo = t.photo,
    cash = t.cash
)

internal fun fromEntity(e: TransactionEntity): ExpenseTransaction = ExpenseTransaction(
    title = e.title,
    amount = amountLabel(e.amountPaise / 100.0),
    isUserAdded = e.isUserAdded,
    category = e.category,
    isIncome = e.isIncome,
    time = e.dateMillis?.let { timeLabel(it) } ?: "",
    message = e.message,
    note = e.note,
    photo = e.photo,
    id = e.id,
    dateMillis = e.dateMillis ?: 0L,
    cash = e.cash
)

// ---------------- reading the old text format, used once ----------------

// The app used to start with four sample expenses. They are not moved.
private val oldDemoEntries = setOf(
    "Food & Dining" to "₹500",
    "Shopping" to "₹1,200",
    "Transportation" to "₹300",
    "Entertainment" to "₹800"
)

private fun isOldDemoEntry(t: ExpenseTransaction): Boolean =
    !t.isUserAdded && t.time.isBlank() && t.note.isBlank() &&
            (t.title to t.amount) in oldDemoEntries

internal fun readOldTransactions(text: String): List<ExpenseTransaction> {
    fun lines(s: String) = s.replace("<nl>", "\n")

    return text.split("\n")
        .mapIndexedNotNull { index, row ->
            val p = row.split("|||", limit = 9)
            if (p.size < 2) return@mapIndexedNotNull null
            ExpenseTransaction(
                title = p[0],
                amount = p[1],
                isUserAdded = if (p.size == 2) index >= 4 else p[2].toBoolean(),
                category = p.getOrElse(3) { "" },
                isIncome = p.getOrElse(4) { "false" }.toBoolean(),
                time = p.getOrElse(5) { "" },
                message = lines(p.getOrElse(6) { "" }),
                note = lines(p.getOrElse(7) { "" }),
                photo = p.getOrElse(8) { "" }
            )
        }
        .filterNot { isOldDemoEntry(it) }
        .mapIndexed { index, t ->
            t.copy(id = index + 1L, dateMillis = parseTimeLabel(t.time) ?: 0L)
        }
}

// ---------------- the store ----------------

object TransactionStore {
    private val MOVED_KEY = booleanPreferencesKey("moved_to_room")
    private val MASKED_KEY = booleanPreferencesKey("old_messages_masked")

    // One thread, so changes are always saved in the order they were made
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val moving = Mutex()
    private var lastId = 0L

    @Synchronized
    fun newId(): Long {
        lastId = maxOf(System.currentTimeMillis(), lastId + 1)
        return lastId
    }

    @Synchronized
    private fun rememberHighestId(id: Long) {
        lastId = maxOf(lastId, id)
    }

    // Goes up when the backup changed the saved list, so the screens load it again
    val changes = MutableStateFlow(0)

    fun tellScreens() = changes.update { it + 1 }

    // First start after an update: move the old transactions into Room,
    // then hide private details in messages that were saved before.
    private suspend fun moveOldOnce(context: Context) = moving.withLock {
        val dao = AppDatabase.get(context).transactionDao()
        val prefs = context.dataStore.data.first()

        if (prefs[MOVED_KEY] != true) {
            val old = prefs[TRANSACTIONS_KEY]
            if (!old.isNullOrBlank()) {
                dao.deleteAll()
                dao.saveAll(readOldTransactions(old).map { toEntity(it) })
            }
            context.dataStore.edit { it[MOVED_KEY] = true }
        }

        if (prefs[MASKED_KEY] != true) {
            val changed = dao.getAll().mapNotNull { row ->
                val masked = maskMessage(row.message)
                if (masked == row.message) null else row.copy(message = masked)
            }
            if (changed.isNotEmpty()) dao.saveAll(changed)
            PaymentStore.maskOld(context)
            context.dataStore.edit {
                // The old text copy also has the full messages. Everything is in Room now.
                it.remove(TRANSACTIONS_KEY)
                it[MASKED_KEY] = true
            }
        }
    }

    suspend fun load(context: Context): List<ExpenseTransaction> = withContext(thread) {
        moveOldOnce(context)
        val dao = AppDatabase.get(context).transactionDao()
        val all = dao.getAll().map { fromEntity(it) }
        rememberHighestId(all.maxOfOrNull { it.id } ?: 0L)
        all
    }

    fun save(context: Context, t: ExpenseTransaction) = change(context) { dao ->
        val row = toEntity(t)
        dao.save(row)
        CloudBackup.onSaved(context.applicationContext, row)
    }

    // Used by the Yes button in the alert, when no screen of the app is open.
    // Returns only after the transaction is really saved.
    internal suspend fun saveFromAlert(context: Context, t: ExpenseTransaction) {
        val app = context.applicationContext
        withContext(thread) {
            moveOldOnce(app)
            val row = toEntity(t)
            AppDatabase.get(app).transactionDao().save(row)
            CloudBackup.onSaved(app, row)
            CloudBackup.uploadAgainLater(app, row.id)
        }
        tellScreens()
        SpendWidget.refresh(app)
    }

    fun delete(context: Context, t: ExpenseTransaction) = change(context) { dao ->
        dao.delete(t.id)
        CloudBackup.onDeleted(context.applicationContext, t.id)
    }

    // ---- used by CloudBackup ----

    internal suspend fun onThread(work: () -> Unit) =
        withContext(NonCancellable + thread) { work() }

    internal suspend fun count(context: Context): Int = withContext(thread) {
        moveOldOnce(context)
        AppDatabase.get(context).transactionDao().getAll().size
    }

    // Compares the saved list with the backup and saves the result, in one go
    internal suspend fun <T> merge(
        context: Context,
        work: (List<TransactionEntity>) -> Pair<MergePlan, T>
    ): T = withContext(thread) {
        moveOldOnce(context)
        val dao = AppDatabase.get(context).transactionDao()
        val (plan, result) = work(dao.getAll())
        if (plan.saveOnPhone.isNotEmpty()) dao.saveAll(plan.saveOnPhone)
        plan.deleteOnPhone.forEach { dao.delete(it) }
        if (plan.saveOnPhone.isNotEmpty() || plan.deleteOnPhone.isNotEmpty()) {
            tellScreens()
            SpendWidget.refresh(context)
        }
        result
    }

    // Used by "Delete my data"
    suspend fun clear(context: Context) = withContext(thread) {
        AppDatabase.get(context).transactionDao().deleteAll()
        PaymentStore.clear(context)
        CashStore.clear(context)
        UdhaarStore.clear(context)
        SpendWidget.refresh(context)
        CloudBackup.forget(context)
        CloudBackup.clearPhoneCopy()
        PinGuard.reset(context)
    }

    private fun change(
        context: Context,
        work: (com.jigss.spendwise.data.TransactionDao) -> Unit
    ) {
        val app = context.applicationContext
        scope.launch {
            try {
                work(AppDatabase.get(app).transactionDao())
                SpendWidget.refresh(app)
            } catch (e: Exception) {
                Log.e("Spendwise", "Could not save a change", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        app,
                        "Could not save this change. Check your phone's storage.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}