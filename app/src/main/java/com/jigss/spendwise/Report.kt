package com.jigss.spendwise

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// The report card. It always covers a calendar month, from the 1st, whatever the budget dates are.

// ---------------- the calculation ----------------

class CategoryLine(val name: String, val spent: Double, val before: Double?)

class MonthReport(
    val start: Long,
    val running: Boolean,          // the month is not over yet
    val spent: Double,
    val received: Double,
    val count: Int,
    val cash: Double,
    val perDay: Double,
    val freeDays: Int,             // days without any spending
    val byDay: List<Double>,       // one value for each day of the month
    val biggest: ExpenseTransaction?,
    val categories: List<CategoryLine>,
    val before: Double?,           // same days of the month before, null when it cannot be compared
    val beforeDays: Int,           // how many days were compared
    val beforeSoFar: Double,       // everything saved in the month before
    val firstUse: Long             // date of the oldest transaction, 0 when there is none
)

private fun dayMath(ms: Long, change: Calendar.() -> Unit): Long =
    BudgetState.startOfDay(Calendar.getInstance().apply { timeInMillis = ms; change() }.timeInMillis)

// monthsAgo: 0 is this month, 1 is last month
fun monthReport(
    transactions: List<ExpenseTransaction>,
    monthsAgo: Int,
    now: Long = System.currentTimeMillis()
): MonthReport {
    val dated = transactions.mapNotNull { t -> txMillis(t)?.let { t to it } }
    val firstUse = dated.minOfOrNull { it.second } ?: 0L

    val start = dayMath(now) {
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, -monthsAgo)
    }
    val next = dayMath(start) { add(Calendar.MONTH, 1) }
    val previous = dayMath(start) { add(Calendar.MONTH, -1) }
    val cal = Calendar.getInstance().apply { timeInMillis = start }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val today = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.DAY_OF_MONTH)
    val daysDone = if (monthsAgo == 0) today else daysInMonth
    val running = monthsAgo == 0 && today < daysInMonth

    fun spends(from: Long, until: Long) =
        dated.filter { !it.first.isIncome && it.second >= from && it.second < until }

    fun total(list: List<Pair<ExpenseTransaction, Long>>) =
        list.sumOf { amountToDouble(it.first.amount) }

    val mine = spends(start, next)
    val byDay = DoubleArray(daysInMonth)
    mine.forEach { (t, ms) ->
        val day = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_MONTH)
        byDay[day - 1] += amountToDouble(t.amount)
    }

    // Days before the app was used are not counted
    val firstDay = if (firstUse in start until next) {
        Calendar.getInstance().apply { timeInMillis = firstUse }.get(Calendar.DAY_OF_MONTH)
    } else 1
    val usedDays = (daysDone - firstDay + 1).coerceAtLeast(1)
    val spent = total(mine)

    // Fair only when the whole month before was used: day 1 to 10 against day 1 to 10
    val previousDays = Calendar.getInstance().apply { timeInMillis = previous }
        .getActualMaximum(Calendar.DAY_OF_MONTH)
    val compareDays = if (running) minOf(daysDone, previousDays) else previousDays
    val compareEnd = dayMath(previous) { add(Calendar.DAY_OF_YEAR, compareDays) }
    val fair = firstUse > 0 && firstUse < dayMath(previous) { add(Calendar.DAY_OF_YEAR, 3) }
    val old = spends(previous, compareEnd)
    val oldByCategory = old.groupBy { categoryFor(it.first) }.mapValues { total(it.value) }

    return MonthReport(
        start = start,
        running = running,
        spent = spent,
        received = dated.filter { it.first.isIncome && it.second >= start && it.second < next }
            .sumOf { amountToDouble(it.first.amount) },
        count = mine.size,
        cash = total(mine.filter { it.first.cash }),
        perDay = spent / usedDays,
        freeDays = (firstDay..daysDone).count { byDay[it - 1] == 0.0 },
        byDay = byDay.toList(),
        biggest = mine.maxByOrNull { amountToDouble(it.first.amount) }?.first,
        categories = mine.groupBy { categoryFor(it.first) }
            .map { (name, list) ->
                CategoryLine(name, total(list), if (fair) oldByCategory[name] ?: 0.0 else null)
            }
            .sortedByDescending { it.spent },
        before = if (fair) total(old) else null,
        beforeDays = compareDays,
        beforeSoFar = total(spends(previous, start)),
        firstUse = firstUse
    )
}

// ---------------- the page ----------------

private fun monthName(ms: Long, year: Boolean = false): String =
    SimpleDateFormat(if (year) "MMMM yyyy" else "MMMM", Locale.ENGLISH).format(Date(ms))

@Composable
fun ReportScreen(transactions: List<ExpenseTransaction>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var monthsAgo by remember { mutableStateOf(0) }
    // Worked out again only when a transaction or the month changes
    val r by remember(transactions, monthsAgo) {
        derivedStateOf { monthReport(transactions, monthsAgo) }
    }
    val previous = dayMath(r.start) { add(Calendar.MONTH, -1) }
    val hasOlder = r.firstUse > 0 && r.firstUse < r.start

    MoneyPage(title = "Report card", onBack = onBack) {
        // Which month
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonthArrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Month before", hasOlder) {
                monthsAgo += 1
            }
            Text(
                monthName(r.start, year = true),
                color = TextWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            MonthArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", monthsAgo > 0) {
                monthsAgo -= 1
            }
        }
        Spacer(modifier = Modifier.height(14.dp))

        // Total
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (monthsAgo == 0) "Spent so far this month" else "Spent in ${monthName(r.start)}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                EyeToggle()
            }
            CountUpMoney(r.spent, 34.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                compareLine(r, monthName(previous)),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
        Spacer(modifier = Modifier.height(14.dp))

        if (r.count == 0) {
            Text(
                "No spending is saved in this month. This page fills up by itself as you add payments.",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportBox("Average per day", rupees(r.perDay), Modifier.weight(1f))
                ReportBox(
                    "Days without spending",
                    if (r.freeDays == 1) "1 day" else "${r.freeDays} days",
                    Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportBox("Paid online", rupees(r.spent - r.cash), Modifier.weight(1f))
                ReportBox("Paid in cash", rupees(r.cash), Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportBox("Money received", rupees(r.received), Modifier.weight(1f))
                ReportBox("Payments", "${r.count}", Modifier.weight(1f))
            }

            ReportHeading("Day by day")
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) { DayBars(r.byDay, growIn(r.start)) }
            }

            r.biggest?.let { t ->
                ReportHeading("Biggest expense")
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryIcon(categoryFor(t), 24)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                t.title,
                                color = TextWhite,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(t.time, color = TextWhiteSoft, fontSize = 12.sp)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            maskIf(t.amount),
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            ReportHeading("Where it went")
            val grow = growIn(r.start)
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    r.categories.forEach { CategoryRow(it, r.spent, monthName(previous), grow) }
                }
            }
        }
    }
}

private fun compareLine(r: MonthReport, previousName: String): String {
    val before = r.before
    if (before != null) {
        val change = r.spent - before
        val with = if (r.running) "the first ${r.beforeDays} days of $previousName" else previousName
        return when {
            abs(change) < 1 -> "The same as in $with."
            change < 0 -> "${rupees(-change)} less than in $with."
            else -> "${rupees(change)} more than in $with."
        }
    }
    if (r.beforeSoFar > 0) {
        val from = SimpleDateFormat("d MMMM", Locale.ENGLISH).format(Date(r.firstUse))
        return "$previousName: ${rupees(r.beforeSoFar)}, saved only from $from, " +
                "so the two months cannot be compared fairly yet."
    }
    return "The comparison starts after one full month in Spendwise."
}

@Composable
private fun DayBars(days: List<Double>, grow: () -> Float) {
    val most = days.maxOrNull() ?: 0.0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEach { value ->
            val part = if (most > 0) (value / most).toFloat() else 0f
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (value > 0) (92 * part).coerceAtLeast(4f).dp else 3.dp)
                    .graphicsLayer {
                        scaleY = grow()
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .background(
                        if (value > 0) AccentPurple else Overlay.copy(alpha = 0.14f),
                        RoundedCornerShape(3.dp)
                    )
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Row(modifier = Modifier.fillMaxWidth()) {
        Text("1", color = TextWhiteSoft, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(
            "Highest day: ${days.indexOf(most) + 1}, ${rupees(most)}",
            color = TextWhiteSoft,
            fontSize = 12.sp
        )
        Text(
            "${days.size}",
            color = TextWhiteSoft,
            fontSize = 12.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CategoryRow(c: CategoryLine, all: Double, previousName: String, grow: () -> Float) {
    val part = if (all > 0) (c.spent / all).toFloat().coerceIn(0f, 1f) else 0f
    val tint = categoryTint(c.name)
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(c.name, 20)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                c.name,
                color = TextWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(rupees(c.spent), color = TextWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(Overlay.copy(alpha = 0.10f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(part)
                    .height(7.dp)
                    .graphicsLayer {
                        scaleX = grow()
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .background(tint, CircleShape)
            )
        }
        if (c.before != null) {
            val change = c.spent - c.before
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                when {
                    abs(change) < 1 -> "Same as $previousName"
                    change < 0 -> "${rupees(-change)} less than $previousName"
                    else -> "${rupees(change)} more than $previousName"
                },
                color = TextWhiteSoft,
                fontSize = 12.sp
            )
        }
    }
}

// ---------------- small pieces ----------------

@Composable
private fun MonthArrow(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .clickable(enabled = on) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (on) TextWhite else TextWhiteSoft.copy(alpha = 0.3f)
        )
    }
}

@Composable
private fun ReportBox(label: String, value: String, modifier: Modifier) {
    GlassCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Text(label, color = TextWhiteSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ReportHeading(text: String) {
    Text(
        text,
        color = TextWhite,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 22.dp, bottom = 10.dp)
    )
}

// A full page with a back button. Used by Report card and Udhaar.
@Composable
internal fun MoneyPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                title,
                color = TextWhite,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 60.dp),
            content = content
        )
    }
}