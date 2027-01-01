package com.jigss.spendwise

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

// ---------------- today in numbers, used by the night message and the widget ----------------

class TodayNumbers(
    val spent: Double,
    val count: Int,
    val biggest: ExpenseTransaction?,
    val left: Double?,       // of today's limit, null without a running budget
    val hideAmounts: Boolean // a privacy PIN is set
)

internal suspend fun todayNumbers(context: Context): TodayNumbers {
    val prefs = context.dataStore.data.first()
    val all = TransactionStore.load(context)
    val budget = prefs[MONTHLY_BUDGET_KEY] ?: 20000.0
    val days = withContext(Dispatchers.Main) {
        // The app may be closed, then the budget dates are not loaded yet
        if (BudgetState.startMillis == 0L || BudgetState.endMillis == 0L) {
            BudgetState.startMillis = prefs[BUDGET_START_KEY] ?: 0L
            BudgetState.endMillis = prefs[BUDGET_END_KEY] ?: 0L
        }
        BudgetState.ensureDefault()
        dailySavings(all, budget)
    }
    val start = BudgetState.startOfDay(System.currentTimeMillis())
    val end = BudgetState.endOfDay(start)
    val today = all.filter { t -> !t.isIncome && txMillis(t)?.let { it in start..end } == true }
    return TodayNumbers(
        spent = today.sumOf { amountToDouble(it.amount) },
        count = today.size,
        biggest = today.maxByOrNull { amountToDouble(it.amount) },
        left = if (days.active) days.leftToday else null,
        hideAmounts = !prefs[PIN_HASH_KEY].isNullOrBlank()
    )
}

// ---------------- the message at 9 in the evening ----------------

object NightSummary {
    const val NIGHT = "com.jigss.spendwise.NIGHT_SUMMARY"
    const val NEW_DAY = "com.jigss.spendwise.NEW_DAY"
    private const val CHANNEL = "night_summary"
    private const val HOUR = 21

    private fun box(context: Context) =
        context.applicationContext.getSharedPreferences("night_summary", Context.MODE_PRIVATE)

    fun isOn(context: Context): Boolean = box(context).getBoolean("on", true)

    fun setOn(context: Context, on: Boolean) {
        box(context).edit().putBoolean("on", on).apply()
        schedule(context)
    }

    private fun alarm(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, NightReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    // Sets the next 9 PM, and midnight for the widget. Calling it again only replaces them.
    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val now = System.currentTimeMillis()

        val night = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        val press = alarm(app, NIGHT, 0)
        // Not exact to the minute, so no extra permission is needed
        if (isOn(app)) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, night, press)
        else alarms.cancel(press)

        // Does not wake the phone. It runs when the phone is used next.
        alarms.set(AlarmManager.RTC, BudgetState.endOfDay(now) + 1_000, alarm(app, NEW_DAY, 1))
    }

    // Returns false when alerts are blocked for Spendwise
    suspend fun show(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false

        val n = todayNumbers(context)
        val waiting = PaymentStore.waiting(context).size
        // Anyone nearby can read a locked phone, so no amounts then
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val hide = n.hideAmounts || locked
        val (title, text) = nightText(n, waiting, hide)

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Night summary", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = Intent(context, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            // Payments that wait for an answer open first
            .putExtra(OpenRequest.EXTRA, waiting > 0)
        val lockScreen = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("Your day in Spendwise")
            .build()
        manager.notify(
            CHANNEL, 2,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, 2, open,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(lockScreen)
                .build()
        )
        return true
    }
}

internal fun nightText(n: TodayNumbers, waiting: Int, hide: Boolean): Pair<String, String> {
    val payments = if (n.count == 1) "1 payment" else "${n.count} payments"
    val title = when {
        n.count == 0 -> "No spending today 🎉"
        hide -> "$payments today"
        else -> "You spent ${rupeesRaw(n.spent)} today"
    }
    val parts = mutableListOf<String>()
    if (n.count > 0 && !hide) {
        parts.add(if (n.count == 1) "1 payment: ${n.biggest?.title}." else "$payments. Biggest: ${n.biggest?.title}, ${n.biggest?.amount}.")
        if (n.left != null) {
            parts.add(
                if (n.left >= 1) "${rupeesRaw(n.left)} of today's limit is left."
                else "Today's limit is used up."
            )
        }
    }
    if (waiting > 0) {
        parts.add(if (waiting == 1) "1 payment is waiting for Yes or No." else "$waiting payments are waiting for Yes or No.")
    }
    if (parts.isEmpty()) {
        parts.add(if (n.count == 0) "Paid in cash? Tap to add it." else "Tap to see your day.")
    }
    return title to parts.joinToString(" ")
}

// Runs at 9 PM, at midnight, and after the phone restarts
class NightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                NightSummary.schedule(app)
                // A very late alarm after midnight would talk about the wrong day
                val evening = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 20
                if (action == NightSummary.NIGHT && evening && NightSummary.isOn(app)) {
                    NightSummary.show(app)
                }
                SpendWidget.refreshNow(app)
            } catch (e: Exception) {
                Log.e("Spendwise", "Night summary failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}

// ---------------- the switch in Preferences ----------------

@Composable
fun NightSummaryRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(NightSummary.isOn(context)) }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(AccentPurple.copy(alpha = 0.18f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🌙", fontSize = 20.sp)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Night summary", color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Your day in one message, around 9 PM", color = TextWhiteSoft, fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = on,
                    onCheckedChange = {
                        on = it
                        NightSummary.setOn(context, it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AccentPurple
                    )
                )
            }
            if (on) {
                TextButton(
                    onClick = {
                        scope.launch {
                            if (!NightSummary.show(context)) {
                                Toast.makeText(
                                    context,
                                    "Alerts are blocked. Allow them in Notification settings.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                ) {
                    Text("Show it now", color = AccentText, fontSize = 13.sp)
                }
            }
        }
    }
}
