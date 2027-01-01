package com.jigss.spendwise

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

val BUDGET_START_KEY = longPreferencesKey("budget_start")
val BUDGET_END_KEY = longPreferencesKey("budget_end")
val BUDGET_ALERT_LEVEL_KEY = intPreferencesKey("budget_alert_level")
val BUDGET_ALERT_PERIOD_KEY = longPreferencesKey("budget_alert_period")

object BudgetAlertState {
    var ready by mutableStateOf(false)
    var lastLevel = 0
    var lastPeriod = 0L
}

// Date of a transaction, or null when it has no saved date
fun txMillis(t: ExpenseTransaction): Long? =
    if (t.dateMillis > 0) t.dateMillis else parseTimeLabel(t.time)

// Reads a label like "24 Dec, 5:30 PM". It has no year, so the latest past date is used.
fun parseTimeLabel(time: String): Long? {
    if (time.isBlank()) return null
    return try {
        val parsed = SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).parse(time)
            ?: return null
        val cal = Calendar.getInstance()
        cal.time = parsed
        val now = Calendar.getInstance()
        cal.set(Calendar.YEAR, now.get(Calendar.YEAR))
        if (cal.after(now)) cal.add(Calendar.YEAR, -1)
        cal.timeInMillis
    } catch (e: Exception) {
        null
    }
}

object BudgetState {
    var startMillis by mutableStateOf(0L)
    var endMillis by mutableStateOf(0L)

    fun startOfDay(ms: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun endOfDay(ms: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 23)
        c.set(Calendar.MINUTE, 59)
        c.set(Calendar.SECOND, 59)
        c.set(Calendar.MILLISECOND, 999)
        return c.timeInMillis
    }

    fun monthRange(): Pair<Long, Long> {
        val c = Calendar.getInstance()
        c.set(Calendar.DAY_OF_MONTH, 1)
        val s = startOfDay(c.timeInMillis)
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
        return s to endOfDay(c.timeInMillis)
    }

    fun nextDaysRange(days: Int): Pair<Long, Long> {
        val c = Calendar.getInstance()
        val s = startOfDay(c.timeInMillis)
        c.add(Calendar.DAY_OF_YEAR, days - 1)
        return s to endOfDay(c.timeInMillis)
    }

    fun ensureDefault() {
        if (startMillis == 0L || endMillis == 0L) {
            val (s, e) = monthRange()
            startMillis = s
            endMillis = e
        }
        startNextMonth()
    }

    // A budget of about one month starts again by itself when it ends.
    // Shorter or longer budgets, like one for a trip, do not repeat.
    private fun startNextMonth() {
        val now = System.currentTimeMillis()
        if (endMillis >= now || totalDays() !in 28..32) return
        var start = startMillis
        var end = endMillis
        while (end < now) {
            val c = Calendar.getInstance()
            c.timeInMillis = end
            c.add(Calendar.DAY_OF_YEAR, 1)
            start = startOfDay(c.timeInMillis)
            c.timeInMillis = start
            c.add(Calendar.MONTH, 1)
            c.add(Calendar.DAY_OF_YEAR, -1)
            end = endOfDay(c.timeInMillis)
        }
        startMillis = start
        endMillis = end
    }

    fun spentIn(list: List<ExpenseTransaction>): Double =
        list.filter { !it.isIncome }
            .filter {
                val ms = txMillis(it)
                ms != null && ms in startMillis..endMillis
            }
            .sumOf { amountToDouble(it.amount) }

    fun daysLeft(): Int {
        val left = ceil((endMillis - System.currentTimeMillis()) / 86_400_000.0).toInt()
        return left.coerceAtLeast(1)
    }

    fun totalDays(): Int =
        ((endMillis - startMillis) / 86_400_000.0).roundToInt().coerceAtLeast(1)

    fun label(): String {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val sc = Calendar.getInstance().apply { timeInMillis = startMillis }
        val ec = Calendar.getInstance().apply { timeInMillis = endMillis }
        val pattern =
            if (sc.get(Calendar.YEAR) == year && ec.get(Calendar.YEAR) == year) "d MMM" else "d MMM yyyy"
        val f = SimpleDateFormat(pattern, Locale.getDefault())
        return f.format(sc.time) + " – " + f.format(ec.time)
    }
}

// ---------------- budget dialog (amount + dates) ----------------

// ---------------- warning popup ----------------

@Composable
fun BudgetWatcher(transactions: List<ExpenseTransaction>, budget: Double) {
    val context = LocalContext.current
    val spent = BudgetState.spentIn(transactions)
    val periodKey = BudgetState.startMillis
    val level = when {
        budget <= 0 -> 0
        spent >= budget -> 2
        spent >= budget * 0.8 -> 1
        else -> 0
    }
    var popup by remember { mutableStateOf(0) }

    LaunchedEffect(level, periodKey, BudgetAlertState.ready) {
        if (!BudgetAlertState.ready) return@LaunchedEffect

        if (BudgetAlertState.lastPeriod != periodKey) {
            BudgetAlertState.lastPeriod = periodKey
            BudgetAlertState.lastLevel = 0
        }
        if (level > BudgetAlertState.lastLevel) {
            popup = level
        }
        BudgetAlertState.lastLevel = level

        context.dataStore.edit {
            it[BUDGET_ALERT_LEVEL_KEY] = level
            it[BUDGET_ALERT_PERIOD_KEY] = periodKey
        }
    }

    if (popup > 0) {
        val percent = if (budget > 0) (spent / budget * 100).toInt() else 0
        AlertDialog(
            onDismissRequest = { popup = 0 },
            title = {
                Text(if (popup == 2) "Budget exceeded" else "Budget almost used")
            },
            text = {
                Text(
                    if (popup == 2) {
                        "You have spent ${rupees(spent)} of your ${rupees(budget)} budget for ${BudgetState.label()}. You are ${rupees(spent - budget)} over."
                    } else {
                        "You have used $percent% of your ${rupees(budget)} budget for ${BudgetState.label()}. ${rupees(budget - spent)} is left."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { popup = 0 }) { Text("OK") }
            }
        )
    }
}
