package com.jigss.spendwise

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Change the section name here
private const val COACH_NAME = "Money Coach"

private val AnAmber = Color(0xFFF59E0B)
private val AnGrey = Color(0xFF94A3B8)

// ---------------- helpers ----------------

private fun anDayRange(daysBack: Int): Pair<Long, Long> {
    val c = Calendar.getInstance()
    c.add(Calendar.DAY_OF_YEAR, -daysBack)
    return BudgetState.startOfDay(c.timeInMillis) to BudgetState.endOfDay(c.timeInMillis)
}

private fun anCompact(v: Double): String =
    if (PrivacyState.hidden) "•"
    else if (v >= 1000) String.format(Locale.US, "%.1fk", v / 1000)
    else v.toInt().toString()

private fun anPct(part: Double, whole: Double): Int =
    if (whole > 0) (part / whole * 100).toInt() else 0

// ---------------- Money Coach: the 15 checks ----------------

private enum class CoachLevel(val label: String, val rank: Int) {
    FIX("Fix first", 3),
    WATCH("Can improve", 2),
    GOOD("Doing well", 1),
    WAIT("Needs more data", 0)
}

private data class CoachPoint(
    val title: String,
    val level: CoachLevel,
    val detail: String,
    val tips: List<String>
)

private fun coachColor(level: CoachLevel): Color = when (level) {
    CoachLevel.FIX -> ExpenseRed
    CoachLevel.WATCH -> AnAmber
    CoachLevel.GOOD -> IncomeGreen
    CoachLevel.WAIT -> AnGrey
}

private fun coachIcon(level: CoachLevel): ImageVector = when (level) {
    CoachLevel.FIX -> Icons.Rounded.PriorityHigh
    CoachLevel.WATCH -> Icons.Rounded.Lightbulb
    CoachLevel.GOOD -> Icons.Rounded.Check
    CoachLevel.WAIT -> Icons.Rounded.HourglassEmpty
}

private fun tipsHeading(level: CoachLevel): String = when (level) {
    CoachLevel.GOOD -> "How to keep it up"
    CoachLevel.WAIT -> "How to unlock this"
    else -> "How to improve"
}

private fun categoryTip(cat: String): String = when (cat) {
    "Food & Dining" -> "Cook at home on two extra days a week and keep eating out for the weekend."
    "Shopping" -> "Wait 24 hours before you buy anything you did not plan."
    "Transport" -> "Share rides, or use a bus or metro for your regular trips."
    "Grocery" -> "Make a list first and shop once a week instead of many small trips."
    "Bills" -> "Check your plans and subscriptions, and cancel the ones you do not use."
    "Entertainment" -> "Keep one subscription at a time and switch when you finish watching."
    "Health" -> "Do not cut needed care. Compare prices for regular items instead."
    else -> "Give these payments a proper category so you can see what they really are."
}

private fun buildCoachPoints(
    transactions: List<ExpenseTransaction>,
    budget: Double
): List<CoachPoint> {
    val points = mutableListOf<CoachPoint>()

    fun point(title: String, level: CoachLevel, detail: String, vararg tips: String) {
        points.add(CoachPoint(title, level, detail, tips.toList()))
    }

    fun amt(t: ExpenseTransaction): Double = amountToDouble(t.amount)

    // Only transactions with a saved date are used here
    val dated = transactions.mapNotNull { t -> txMillis(t)?.let { ms -> t to ms } }
    val datedExpenses = dated.filter { !it.first.isIncome }

    fun spentBetween(from: Long, to: Long): Double =
        datedExpenses.filter { it.second in from..to }.sumOf { amt(it.first) }

    val period = dated.filter { it.second in BudgetState.startMillis..BudgetState.endMillis }
    val expenses = period.filter { !it.first.isIncome }.map { it.first }
    val spent = expenses.sumOf { amt(it) }
    val income = period.filter { it.first.isIncome }.sumOf { amt(it.first) }
    val enough = expenses.size >= 3 && spent > 0

    val daysLeft = BudgetState.daysLeft().coerceAtLeast(1)
    val totalDays = BudgetState.totalDays().coerceAtLeast(1)
    val dayNo = (totalDays - daysLeft + 1).coerceAtLeast(1)

    val todayRange = anDayRange(0)
    val today = spentBetween(todayRange.first, todayRange.second)

    val byCategory = expenses
        .groupBy { categoryFor(it) }
        .map { (name, items) -> name to items.sumOf { amt(it) } }
        .sortedByDescending { it.second }

    // 1. Budget pace
    val usedPct = anPct(spent, budget)
    val timePct = (dayNo * 100 / totalDays).coerceAtMost(100)
    if (budget <= 0) {
        point(
            "Budget pace", CoachLevel.WAIT,
            "Set a budget to see if you are spending too fast.",
            "Tap Budget on the Home screen and set an amount."
        )
    } else {
        val level = when {
            spent >= budget || usedPct > timePct + 15 -> CoachLevel.FIX
            usedPct > timePct -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        val perDay = (budget - spent).coerceAtLeast(0.0) / daysLeft
        point(
            "Budget pace", level,
            "You have used $usedPct% of your budget and $timePct% of the time has passed.",
            if (spent >= budget) "Your budget is finished. Pay only for needs until it restarts."
            else "Stay under ${rupees(perDay)} a day for the next $daysLeft days.",
            "Pay for needs like bills and groceries first, and wants after that."
        )
    }

    // 2. Forecast
    val projected = spent / dayNo * totalDays
    if (dayNo < 3 || budget <= 0 || spent <= 0) {
        point(
            "Period-end forecast", CoachLevel.WAIT,
            "Needs a budget and about 3 days of spending.",
            "Keep adding your payments. This appears by itself."
        )
    } else {
        val level = when {
            projected > budget -> CoachLevel.FIX
            projected > budget * 0.85 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Period-end forecast", level,
            "At this pace you will spend about ${rupees(projected)} of your ${rupees(budget)} budget.",
            if (projected > budget)
                "You need to save about ${rupees((projected - budget) / daysLeft)} a day to finish within budget."
            else "Keep your daily spending the same and you will finish within budget.",
            "Move big purchases to the next budget period if they can wait."
        )
    }

    // 3. Savings rate
    if (income <= 0) {
        point(
            "Savings rate", CoachLevel.WAIT,
            "Add your income to see how much of it you keep.",
            "Tap Income on the Home screen and add your salary or pocket money."
        )
    } else {
        val rate = anPct(income - spent, income)
        val level = when {
            spent > income -> CoachLevel.FIX
            rate < 20 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Savings rate", level,
            if (spent > income) "You spent ${rupees(spent - income)} more than you earned in this period."
            else "You kept $rate% of your income. 20% is a common target.",
            "Move ${rupees(income * 0.2)} to savings on the day your income arrives.",
            "If 20% is too much right now, start with 5% and raise it slowly."
        )
    }

    // 4. Category limits
    val limits = SavingsState.catBudgets.toMap().filter { it.value > 0 }
    if (limits.isEmpty()) {
        point(
            "Category limits", CoachLevel.WATCH,
            "You have not set a limit for any category yet.",
            "Open Savings, then Category budgets, and tap Add.",
            "Start with only one limit, for the category where you spend the most."
        )
    } else {
        val spentByCat = byCategory.toMap()
        val over = limits.filter { (spentByCat[it.key] ?: 0.0) >= it.value }.keys
        val near = limits.filter {
            val s = spentByCat[it.key] ?: 0.0
            s >= it.value * 0.8 && s < it.value
        }.keys
        val level = when {
            over.isNotEmpty() -> CoachLevel.FIX
            near.isNotEmpty() -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Category limits", level,
            when {
                over.isNotEmpty() -> "Limit reached: ${over.joinToString(", ")}."
                near.isNotEmpty() -> "Almost at the limit: ${near.joinToString(", ")}."
                else -> "All your category limits are safe."
            },
            "Pause spending in a category once it crosses 80%.",
            "If you cross the same limit every time, set a more realistic one."
        )
    }

    // 5. Today's spending
    if (budget <= 0) {
        point(
            "Today's spending", CoachLevel.WAIT,
            "Set a budget to get a safe amount for each day.",
            "Tap Budget on the Home screen and set an amount."
        )
    } else {
        val safeToday = dailySavings(transactions, budget).limitToday
        val level = when {
            today <= safeToday -> CoachLevel.GOOD
            today > safeToday * 2 -> CoachLevel.FIX
            else -> CoachLevel.WATCH
        }
        point(
            "Today's spending", level,
            "You spent ${rupees(today)} today. The safe amount for today was ${rupees(safeToday)}.",
            if (today > safeToday) "Try to keep tomorrow light to balance today."
            else "What you do not spend today raises your safe amount for the next days.",
            "Check this number before you buy something, not after."
        )
    }

    // 6. Week trend
    val thisWeek = spentBetween(anDayRange(6).first, todayRange.second)
    val lastWeek = spentBetween(anDayRange(13).first, anDayRange(7).second)
    if (lastWeek <= 0) {
        point(
            "Weekly trend", CoachLevel.WAIT,
            "Needs spending from the week before to compare.",
            "Keep adding your payments for two weeks."
        )
    } else {
        val change = ((thisWeek - lastWeek) / lastWeek * 100).toInt()
        val level = when {
            change >= 50 -> CoachLevel.FIX
            change >= 10 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Weekly trend", level,
            when {
                change > 0 -> "You spent $change% more in the last 7 days than in the 7 days before."
                change < 0 -> "You spent ${-change}% less in the last 7 days than in the 7 days before."
                else -> "Your spending is the same as the week before."
            },
            "Open History and look for the payments that were not there last week.",
            "Aim for ${rupees(lastWeek)} or less in the next 7 days."
        )
    }

    // 7. Top category
    val top = byCategory.firstOrNull()
    if (!enough || top == null) {
        point(
            "Top category", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Add your expenses with a category."
        )
    } else {
        val share = anPct(top.second, spent)
        val level = when {
            share >= 50 -> CoachLevel.FIX
            share >= 35 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Top category", level,
            "${top.first} takes $share% of your spending, ${rupees(top.second)} so far.",
            categoryTip(top.first),
            "Cutting it by just 10% would have saved you ${rupees(top.second * 0.1)}."
        )
    }

    // 8. Needs and wants
    if (!enough) {
        point(
            "Needs and wants", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Add your expenses with a category."
        )
    } else {
        val wants = byCategory
            .filter { it.first in listOf("Food & Dining", "Shopping", "Entertainment") }
            .sumOf { it.second }
        val share = anPct(wants, spent)
        val level = when {
            share >= 60 -> CoachLevel.FIX
            share >= 40 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Needs and wants", level,
            "Dining, shopping and entertainment make up $share% of your spending.",
            "Decide a fixed amount for fun at the start of the period, and stop when it is used.",
            "Before you pay, ask: would I still want this next week?"
        )
    }

    // 9. Biggest expense
    val biggest = expenses.maxByOrNull { amt(it) }
    if (!enough || biggest == null) {
        point(
            "Biggest expense", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Add your expenses as they happen."
        )
    } else {
        val share = anPct(amt(biggest), spent)
        point(
            "Biggest expense", if (share >= 40) CoachLevel.WATCH else CoachLevel.GOOD,
            "${rupees(amt(biggest))} on ${biggest.title}, which is $share% of your spending.",
            "If you knew it was coming, make a savings goal for it next time.",
            "Compare prices in two or three places before any big payment."
        )
    }

    // 10. Weekends
    val monthBack = anDayRange(27).first
    val last28 = datedExpenses.filter { it.second in monthBack..todayRange.second }
    if (last28.size < 5) {
        point(
            "Weekend spending", CoachLevel.WAIT,
            "Needs at least 5 expenses in the last 4 weeks.",
            "Keep adding your payments."
        )
    } else {
        val weekendTotal = last28.filter { (_, ms) ->
            val c = Calendar.getInstance()
            c.timeInMillis = ms
            val d = c.get(Calendar.DAY_OF_WEEK)
            d == Calendar.SATURDAY || d == Calendar.SUNDAY
        }.sumOf { amt(it.first) }
        val weekend = weekendTotal / 8
        val weekday = (last28.sumOf { amt(it.first) } - weekendTotal) / 20
        val level = when {
            weekend > weekday * 2.5 -> CoachLevel.FIX
            weekend > weekday * 1.5 -> CoachLevel.WATCH
            else -> CoachLevel.GOOD
        }
        point(
            "Weekend spending", level,
            "In the last 4 weeks you spent about ${rupees(weekend)} a day on weekends and ${rupees(weekday)} on weekdays.",
            "Set a weekend amount on Friday and stick to it.",
            "Plan one free activity each weekend, like a walk or a movie at home."
        )
    }

    // 11. Repeat payments
    val repeat = expenses
        .groupBy { it.title.trim().lowercase() }
        .values
        .maxByOrNull { it.size }
    if (!enough || repeat == null) {
        point(
            "Repeat payments", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Add your expenses with the shop or person's name."
        )
    } else {
        point(
            "Repeat payments", if (repeat.size >= 4) CoachLevel.WATCH else CoachLevel.GOOD,
            if (repeat.size >= 2)
                "You paid ${repeat.first().title} ${repeat.size} times, ${rupees(repeat.sumOf { amt(it) })} in total."
            else "You have not paid the same place twice in this period.",
            "If it is a habit, skip it once a week and see the difference.",
            "If you need it often, check for a monthly pass or a bigger pack."
        )
    }

    // 12. Small payments
    val small = expenses.filter { amt(it) <= 200 }
    if (!enough) {
        point(
            "Small payments", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Add small payments too, like tea, snacks and auto."
        )
    } else {
        val smallTotal = small.sumOf { amt(it) }
        val share = anPct(smallTotal, spent)
        point(
            "Small payments",
            if (small.size >= 15 || share >= 25) CoachLevel.WATCH else CoachLevel.GOOD,
            "${small.size} payments of ₹200 or less add up to ${rupees(smallTotal)}, $share% of your spending.",
            "Keep a small weekly amount for snacks and tea, and stop when it is used.",
            "Carry water and a snack when you go out."
        )
    }

    // 13. No-spend days
    val firstDate = datedExpenses.minOfOrNull { it.second }
    if (firstDate == null || firstDate > anDayRange(6).second) {
        point(
            "No-spend days", CoachLevel.WAIT,
            "Needs one full week of your spending.",
            "Keep adding your payments for 7 days."
        )
    } else {
        val free = (0..6).count { back ->
            val r = anDayRange(back)
            spentBetween(r.first, r.second) <= 0
        }
        point(
            "No-spend days", if (free >= 2) CoachLevel.GOOD else CoachLevel.WATCH,
            "You had $free no-spend days in the last 7 days.",
            "Pick 2 fixed days a week, like Tuesday and Thursday, when you spend nothing.",
            "Buy what you need for those days in advance."
        )
    }

    // 14. Savings goals
    val goals = SavingsState.goals.toList()
    if (goals.isEmpty()) {
        point(
            "Savings goals", CoachLevel.WATCH,
            "You do not have a savings goal yet.",
            "Open Savings and tap New goal.",
            "Start with a small emergency fund, then add something you want."
        )
    } else {
        val saved = goals.sumOf { it.saved }
        val target = goals.sumOf { it.target }
        val late = goals.filter {
            it.deadline > 0 && it.deadline < System.currentTimeMillis() && it.saved < it.target
        }
        point(
            "Savings goals",
            if (saved <= 0 || late.isNotEmpty()) CoachLevel.WATCH else CoachLevel.GOOD,
            if (late.isNotEmpty()) "The target date has passed for ${late.first().name}."
            else "You have saved ${rupees(saved)} of ${rupees(target)} across your goals.",
            if (late.isNotEmpty()) "Set a new date that you can really reach."
            else "Add a fixed amount every week, even a small one.",
            "Add money to your goal right after your income comes in."
        )
    }

    // 15. Unsorted payments
    if (!enough) {
        point(
            "Unsorted payments", CoachLevel.WAIT,
            "Needs at least 3 expenses in this budget period.",
            "Pick a category when you add an expense."
        )
    } else {
        val unsorted = expenses.count { categoryFor(it) in listOf("Personal use", "Others") }
        val share = unsorted * 100 / expenses.size
        point(
            "Unsorted payments", if (share >= 30) CoachLevel.WATCH else CoachLevel.GOOD,
            "$unsorted of ${expenses.size} payments are in Personal use or Others.",
            "Tap a payment, press Edit and choose the right category.",
            "Better categories make all the other tips here more accurate."
        )
    }

    // Most important first
    return points.sortedByDescending { it.level.rank }
}

// ---------------- Analytics screen ----------------

@Composable
fun AnalyticsScreenPro(
    transactions: List<ExpenseTransaction>,
    budget: Double
) {
    val pageScroll = rememberScrollState()
    var showCoach by remember { mutableStateOf(false) }
    var openTitle by remember { mutableStateOf<String?>(null) }

    val coach = buildCoachPoints(transactions, budget)

    if (showCoach) {
        CoachScreen(
            points = coach,
            openTitle = openTitle,
            onOpenChange = { openTitle = it },
            onBack = { showCoach = false }
        )
        return
    }

    val expenses = transactions.filter { !it.isIncome }
    val totalSpent = expenses.sumOf { amountToDouble(it.amount) }
    val totalIncome = transactions.filter { it.isIncome }.sumOf { amountToDouble(it.amount) }
    val biggest = expenses.maxByOrNull { amountToDouble(it.amount) }

    val byCategory = expenses
        .groupBy { categoryFor(it) }
        .map { (name, items) -> name to items.sumOf { amountToDouble(it.amount) } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
    val top = byCategory.firstOrNull()

    val periodSpent = BudgetState.spentIn(transactions)
    val daysLeft = BudgetState.daysLeft().coerceAtLeast(1)
    val totalDays = BudgetState.totalDays().coerceAtLeast(1)
    val dayNo = (totalDays - daysLeft + 1).coerceAtLeast(1)
    val remaining = (budget - periodSpent).coerceAtLeast(0.0)
    val safePerDay = dailySavings(transactions, budget).leftToday
    val projected = periodSpent / dayNo * totalDays
    val usedFraction =
        if (budget > 0) (periodSpent / budget).toFloat().coerceIn(0f, 1f) else 0f

    val week = (6 downTo 0).map { back ->
        val (s, e) = anDayRange(back)
        val label = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(s))
        val total = expenses
            .filter { t -> txMillis(t)?.let { it in s..e } ?: false }
            .sumOf { amountToDouble(it.amount) }
        label to total
    }
    val weekTotal = week.sumOf { it.second }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(pageScroll)
        ) {
            Spacer(modifier = Modifier.height(28.dp))

            Text(
                "Analytics",
                color = TextWhite,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text("Your money, explained simply", color = TextWhiteSoft, fontSize = 14.sp)

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Hero: safe to spend today ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 40.dp, y = (-40).dp)
                        .size(150.dp)
                        .background(Color.White.copy(alpha = 0.10f), CircleShape)
                )

                Column(modifier = Modifier.padding(22.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Safe to spend today",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        EyeToggle()
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        rupees(safePerDay),
                        color = Color.White,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    AnBar(
                        progress = usedFraction,
                        color = Color.White,
                        track = Color.White.copy(alpha = 0.22f)
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        if (periodSpent >= budget)
                            "You have reached this period's budget of ${rupees(budget)}"
                        else
                            "${rupees(remaining)} left of ${rupees(budget)} · $daysLeft days to go",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // ---- Two quick stats ----
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AnStat(
                    label = "Biggest expense",
                    value = if (biggest == null) "–" else rupees(amountToDouble(biggest.amount)),
                    sub = biggest?.title ?: "No expenses yet",
                    modifier = Modifier.weight(1f)
                )
                AnStat(
                    label = "Top category",
                    value = top?.first ?: "–",
                    sub = if (top != null && totalSpent > 0)
                        "${anPct(top.second, totalSpent)}% of spending"
                    else "No expenses yet",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Money Coach: top 3 ----
            CoachPreview(
                points = coach,
                onOpen = { title ->
                    openTitle = title
                    showCoach = true
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Forecast ----
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    AnTitle("Period-end forecast")
                    Spacer(modifier = Modifier.height(10.dp))

                    if (dayNo < 3 || budget <= 0) {
                        Text(
                            "Needs a few more days of data to forecast.",
                            color = TextWhiteSoft,
                            fontSize = 13.sp
                        )
                    } else {
                        val (statusText, statusColor) = when {
                            projected > budget ->
                                "On track to go over by ${rupees(projected - budget)}" to ExpenseRed
                            projected > budget * 0.85 ->
                                "Close to your limit. Spend a little slower." to AnAmber
                            else ->
                                "Comfortably within your budget" to IncomeGreen
                        }

                        Text(
                            rupees(projected),
                            color = TextWhite,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "expected spending by the end of your budget period",
                            color = TextWhiteSoft,
                            fontSize = 12.sp
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        AnBar(
                            progress = (projected / budget).toFloat(),
                            color = statusColor,
                            track = Overlay.copy(alpha = 0.12f)
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        AnPill(statusText, statusColor)

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            "Estimate: assumes your spending continues at the pace so far.",
                            color = TextWhiteSoft,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Last 7 days ----
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    AnTitle("Last 7 days")
                    Text(
                        if (weekTotal > 0)
                            "${rupees(weekTotal)} spent · about ${rupees(weekTotal / 7)} a day"
                        else "No dated expenses in the last 7 days yet",
                        color = TextWhiteSoft,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AnWeekChart(week)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Categories ----
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    AnTitle("Where your money goes")
                    Text("All your expenses, by category", color = TextWhiteSoft, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(10.dp))

                    if (byCategory.isEmpty()) {
                        Text(
                            "Add a few expenses to see this.",
                            color = TextWhiteSoft,
                            fontSize = 13.sp
                        )
                    }

                    byCategory.take(5).forEach { (cat, amount) ->
                        AnCategoryRow(cat, amount, totalSpent)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Income vs spent ----
            val barMax = maxOf(totalIncome, totalSpent, 1.0)
            val savingsText = when {
                totalIncome <= 0.0 -> "Add income to see your savings rate."
                totalIncome >= totalSpent ->
                    "You kept ${anPct(totalIncome - totalSpent, totalIncome)}% of the income you added."
                else -> "You have spent more than the income you added."
            }

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    AnTitle("Income vs spent")
                    Spacer(modifier = Modifier.height(12.dp))
                    AnCompare("Income", totalIncome, barMax, IncomeGreen)
                    AnCompare("Spent", totalSpent, barMax, ExpenseRed)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(savingsText, color = TextWhiteSoft, fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(140.dp))
        }
    }
}

// ---------------- Money Coach: card on Analytics ----------------

@Composable
private fun CoachPreview(points: List<CoachPoint>, onOpen: (String?) -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    AnTitle(COACH_NAME)
                    Text("Your top 3 points right now", color = TextWhiteSoft, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentPurple.copy(alpha = 0.12f))
                        .border(
                            1.dp,
                            AccentPurple.copy(alpha = 0.30f),
                            RoundedCornerShape(50)
                        )
                        .clickable { onOpen(null) }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        "View all ${points.size}",
                        color = AccentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            points.take(3).forEach { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpen(p.title) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    CoachBadge(p.level)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            p.title,
                            color = TextWhite,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            p.detail,
                            color = TextWhiteSoft,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            tipsHeading(p.level),
                            color = AccentText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

// ---------------- Money Coach: full page ----------------

@Composable
private fun CoachScreen(
    points: List<CoachPoint>,
    openTitle: String?,
    onOpenChange: (String?) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(GlassFill)
                        .border(1.dp, GlassBorder, CircleShape)
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = TextWhite,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        COACH_NAME,
                        color = TextWhite,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "${points.size} points, most important first",
                        color = TextWhiteSoft,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ---- Summary ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf(CoachLevel.FIX, CoachLevel.WATCH, CoachLevel.GOOD).forEach { level ->
                        Column {
                            Text(
                                points.count { it.level == level }.toString(),
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                level.label,
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // ---- Points, grouped by priority ----
            listOf(
                CoachLevel.FIX,
                CoachLevel.WATCH,
                CoachLevel.GOOD,
                CoachLevel.WAIT
            ).forEach { level ->
                val group = points.filter { it.level == level }
                if (group.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(22.dp))
                    Text(
                        level.label,
                        color = TextWhite,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    group.forEach { p ->
                        CoachCard(
                            number = points.indexOf(p) + 1,
                            point = p,
                            isOpen = openTitle == p.title,
                            onClick = {
                                onOpenChange(if (openTitle == p.title) null else p.title)
                            }
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "Based on dated transactions in your current budget period, unless a point says otherwise. These are general tips, not financial advice.",
                color = TextWhiteSoft,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(140.dp))
        }
    }
}

@Composable
private fun CoachCard(
    number: Int,
    point: CoachPoint,
    isOpen: Boolean,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                CoachBadge(point.level)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "$number. ${point.title}",
                        color = TextWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        point.detail,
                        color = TextWhiteSoft,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    if (isOpen) Icons.Rounded.KeyboardArrowUp
                    else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isOpen) "Close" else "Open",
                    tint = TextWhiteSoft,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isOpen) {
                Spacer(modifier = Modifier.height(14.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AccentPurple.copy(alpha = 0.12f))
                        .padding(14.dp)
                ) {
                    Text(
                        tipsHeading(point.level),
                        color = AccentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    point.tips.forEach { tip ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(6.dp)
                                    .background(AccentText, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                tip,
                                color = TextWhite,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoachBadge(level: CoachLevel) {
    val color = coachColor(level)
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(color.copy(alpha = 0.15f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            coachIcon(level),
            contentDescription = level.label,
            tint = color,
            modifier = Modifier.size(19.dp)
        )
    }
}

// ---------------- small pieces ----------------

@Composable
private fun AnTitle(text: String) {
    Text(text, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun AnPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AnBar(progress: Float, color: Color, track: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(track)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

@Composable
private fun AnStat(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(label, color = TextWhiteSoft, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                value,
                color = TextWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                sub,
                color = TextWhiteSoft,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AnWeekChart(days: List<Pair<String, Double>>) {
    val maxValue = (days.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEachIndexed { index, (label, value) ->
            val isToday = index == days.size - 1

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                if (value > 0) {
                    Text(anCompact(value), color = TextWhiteSoft, fontSize = 10.sp, maxLines = 1)
                }

                Spacer(modifier = Modifier.height(4.dp))

                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(maxOf(4f, (value / maxValue * 90).toFloat()).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            when {
                                value <= 0 -> Overlay.copy(alpha = 0.12f)
                                isToday -> BalanceEnd
                                else -> AccentPurple.copy(alpha = 0.75f)
                            }
                        )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    label,
                    color = if (isToday) TextWhite else TextWhiteSoft,
                    fontSize = 11.sp,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun AnCategoryRow(cat: String, amount: Double, total: Double) {
    val tint = categoryTint(cat)
    val share = if (total > 0) (amount / total).toFloat().coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(tint.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CategoryIcon(cat, 20)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    cat,
                    color = TextWhite,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "${(share * 100).toInt()}% of spending",
                    color = TextWhiteSoft,
                    fontSize = 11.sp
                )
            }

            Text(
                rupees(amount),
                color = TextWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        AnBar(progress = share, color = tint, track = Overlay.copy(alpha = 0.10f))
    }
}

@Composable
private fun AnCompare(label: String, value: Double, max: Double, color: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, color = TextWhite, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(rupees(value), color = TextWhiteSoft, fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.height(6.dp))
        AnBar(
            progress = (value / max).toFloat(),
            color = color,
            track = Overlay.copy(alpha = 0.12f)
        )
    }
}