package com.jigss.spendwise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun sameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

private fun dayLabel(ms: Long?): String {
    if (ms == null) return "Earlier"
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    val now = Calendar.getInstance()
    if (sameDay(c, now)) return "Today"
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (sameDay(c, now)) return "Yesterday"
    return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(ms))
}

@Composable
fun RecentTransactionsSection(
    transactions: List<ExpenseTransaction>,
    onOpen: (ExpenseTransaction) -> Unit,
    onViewAll: () -> Unit,
    limit: Int = 5
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Recent transactions",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite
            )
            if (transactions.isNotEmpty()) {
                Text(
                    "Your latest activity",
                    fontSize = 13.sp,
                    color = TextWhiteSoft
                )
            }
        }

        if (transactions.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AccentPurple.copy(alpha = 0.12f))
                    .border(1.dp, AccentPurple.copy(alpha = 0.30f), RoundedCornerShape(50))
                    .clickable { onViewAll() }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    "View all",
                    color = AccentText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    if (transactions.isEmpty()) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(AccentPurple.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.History,
                        contentDescription = null,
                        tint = AccentText,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    "No transactions yet",
                    color = TextWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Tap the + button to add your first expense or income.",
                    color = TextWhiteSoft,
                    fontSize = 13.sp
                )
            }
        }
        return
    }

    val recent = transactions
        .reversed()
        .sortedByDescending { txMillis(it) ?: 0L }
        .take(limit)

    val groups = recent.groupBy { dayLabel(txMillis(it)) }

    groups.entries.forEachIndexed { groupIndex, entry ->
        if (groupIndex > 0) Spacer(modifier = Modifier.height(16.dp))

        Text(
            entry.key.uppercase(),
            color = TextWhiteSoft,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                entry.value.forEachIndexed { i, t ->
                    TxRow(t = t, onClick = { onOpen(t) })
                    if (i < entry.value.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 74.dp, end = 16.dp)
                                .height(1.dp)
                                .background(Overlay.copy(alpha = 0.08f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TxRow(t: ExpenseTransaction, onClick: () -> Unit) {
    val cat = if (t.isIncome) "Income" else categoryFor(t)
    val tint = categoryTint(cat)
    val clock = t.time.split(", ", limit = 2).getOrNull(1) ?: ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(tint.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            CategoryIcon(cat, 24)
        }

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
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                cat,
                color = tint,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                maskIf(if (t.isIncome) "+${t.amount}" else "−${t.amount}"),
                color = if (t.isIncome) IncomeGreen else TextWhite,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (clock.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(clock, color = TextWhiteSoft, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

