package com.jigss.spendwise

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

// ---------------- calculation ----------------

data class DaySaved(
    val dayMillis: Long,
    val spent: Double,
    val saved: Double // minus means overspent
)

data class DailySavings(
    val active: Boolean,
    val dailyLimit: Double,
    val limitToday: Double,
    val spentToday: Double,
    val leftToday: Double,
    val total: Double,
    val days: List<DaySaved> // newest first, today not included
)

private fun nextDay(ms: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    c.add(Calendar.DAY_OF_YEAR, 1)
    return BudgetState.startOfDay(c.timeInMillis)
}

fun dailySavings(transactions: List<ExpenseTransaction>, budget: Double): DailySavings {
    val start = BudgetState.startMillis
    val end = BudgetState.endMillis
    if (budget <= 0 || start <= 0 || end <= start) {
        return DailySavings(false, 0.0, 0.0, 0.0, 0.0, 0.0, emptyList())
    }

    val dayMs = 86_400_000.0
    val now = System.currentTimeMillis()
    val todayStart = BudgetState.startOfDay(now)
    val firstDay = BudgetState.startOfDay(start)
    val active = now in firstDay..end

    val totalDays = ((end - firstDay) / dayMs).roundToInt().coerceAtLeast(1)
    val exact = budget / totalDays
    val dailyLimit = if (exact >= 1) floor(exact) else exact

    val dated = transactions.mapNotNull { t -> txMillis(t)?.let { ms -> t to ms } }
    val spentByDay = dated
        .filter { !it.first.isIncome && it.second in firstDay..end }
        .groupBy { BudgetState.startOfDay(it.second) }
        .mapValues { (_, list) -> list.sumOf { amountToDouble(it.first.amount) } }

    // Start counting from the first transaction, so days before
    // the app was used are not shown as savings
    val firstUse = dated.minOfOrNull { it.second }?.let { BudgetState.startOfDay(it) } ?: todayStart

    val days = mutableListOf<DaySaved>()
    var day = maxOf(firstDay, firstUse)
    while (day < todayStart && day <= end) {
        val spent = spentByDay[day] ?: 0.0
        days.add(DaySaved(day, spent, dailyLimit - spent))
        day = nextDay(day)
    }
    val total = days.sumOf { it.saved }

    val spentToday = spentByDay[todayStart] ?: 0.0
    val spentBefore = spentByDay.filterKeys { it < todayStart }.values.sum()
    val daysLeft = ((end - todayStart) / dayMs).roundToInt().coerceAtLeast(1)
    val limitToday =
        if (!active) 0.0
        else minOf(dailyLimit, (budget - spentBefore).coerceAtLeast(0.0) / daysLeft)

    return DailySavings(
        active = active,
        dailyLimit = dailyLimit,
        limitToday = limitToday,
        spentToday = spentToday,
        leftToday = (limitToday - spentToday).coerceAtLeast(0.0),
        total = total,
        days = days.reversed()
    )
}

private fun savedDayLabel(ms: Long): String {
    val c = Calendar.getInstance()
    c.add(Calendar.DAY_OF_YEAR, -1)
    return if (BudgetState.startOfDay(c.timeInMillis) == ms) "Yesterday"
    else SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(ms))
}

// ---------------- Home: four square cards ----------------

@Composable
fun HomeQuickRow(
    transactions: List<ExpenseTransaction>,
    budget: Double,
    onExpense: () -> Unit,
    onIncome: () -> Unit,
    onBudget: () -> Unit
) {
    var showSaved by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        QuickActionPro("Expense", Icons.Rounded.Add, ExpenseRed, Modifier.weight(1f), onExpense)
        QuickActionPro("Income", Icons.Rounded.ArrowDownward, IncomeGreen, Modifier.weight(1f), onIncome)
        QuickActionPro("Budget", Icons.Rounded.AccountBalanceWallet, AccentText, Modifier.weight(1f), onBudget)
        QuickActionPro("Saved", Icons.Rounded.Savings, ThemeState.palette.tints[3], Modifier.weight(1f)) {
            showSaved = true
        }
    }

    if (showSaved) {
        SavedDetailsSheet(
            s = dailySavings(transactions, budget),
            onSetBudget = {
                showSaved = false
                onBudget()
            },
            onDismiss = { showSaved = false }
        )
    }
}

// ---------------- Saved so far: full details ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedDetailsSheet(
    s: DailySavings,
    onSetBudget: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PanelColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            item {
                Text(
                    if (s.total < 0) "Overspent so far" else "Saved so far",
                    color = TextWhiteSoft,
                    fontSize = 14.sp
                )
                Text(
                    rupees(abs(s.total)),
                    color = if (s.total < 0) ExpenseRed else IncomeGreen,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    when (s.days.size) {
                        0 -> BudgetState.label()
                        1 -> "From 1 day · ${BudgetState.label()}"
                        else -> "From ${s.days.size} days · ${BudgetState.label()}"
                    },
                    color = TextWhiteSoft,
                    fontSize = 13.sp
                )

                Spacer(modifier = Modifier.height(16.dp))

                if (s.active) {
                    TodayLimit(s)
                } else {
                    BudgetNotRunning(onSetBudget)
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    "Day by day",
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))

                if (s.days.isEmpty()) {
                    Text(
                        if (s.active) "No completed days yet. Today will be added here tomorrow."
                        else "No days to show for this budget.",
                        color = TextWhiteSoft,
                        fontSize = 13.sp
                    )
                }
            }

            items(s.days) { SavedDayRow(it, s.dailyLimit) }

            item {
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(AccentPurple.copy(alpha = 0.12f))
                        .padding(16.dp)
                ) {
                    Text(
                        "How this works",
                        color = AccentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Your budget gives you ${rupees(s.dailyLimit)} a day. What you do not spend is added here, and it does not raise the next day's limit. If you overspend, it is taken from here first.",
                        color = TextWhite,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Counted from the first transaction you added. A day with no spending added counts as fully saved, so add every payment. This is the unspent part of your budget, not money moved in your bank.",
                    color = TextWhiteSoft,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun BudgetNotRunning(onSetBudget: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
            .clickable { onSetBudget() }
            .padding(16.dp)
    ) {
        Text(
            "This budget is not running today",
            color = TextWhite,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Its dates are ${BudgetState.label()}. Pick new dates to start saving again.",
            color = TextWhiteSoft,
            fontSize = 13.sp,
            lineHeight = 18.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "Set new budget",
            color = AccentText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TodayLimit(s: DailySavings) {
    val over = s.spentToday > s.limitToday
    val progress =
        if (s.limitToday > 0) (s.spentToday / s.limitToday).toFloat().coerceIn(0f, 1f)
        else if (s.spentToday > 0) 1f else 0f

    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            if (over) "Over today's limit by ${rupees(s.spentToday - s.limitToday)}"
            else "${rupees(s.leftToday)} left today",
            color = if (over) ExpenseRed else TextWhite,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text("Limit ${rupees(s.limitToday)}", color = TextWhiteSoft, fontSize = 13.sp)
    }

    Spacer(modifier = Modifier.height(8.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(Overlay.copy(alpha = 0.10f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress)
                .clip(RoundedCornerShape(50))
                .background(if (over) ExpenseRed else AccentPurple)
        )
    }
}

@Composable
private fun SavedDayRow(d: DaySaved, dailyLimit: Double) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                savedDayLabel(d.dayMillis),
                color = TextWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                if (d.spent <= 0) "No spending added"
                else "Spent ${rupees(d.spent)} of ${rupees(dailyLimit)}",
                color = TextWhiteSoft,
                fontSize = 12.sp
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                (if (d.saved < 0) "−" else "+") + rupees(abs(d.saved)),
                color = if (d.saved < 0) ExpenseRed else IncomeGreen,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (d.saved < 0) "overspent" else "saved",
                color = TextWhiteSoft,
                fontSize = 11.sp
            )
        }
    }
}