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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.util.Calendar

@Composable
fun QuickActionPro(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.06f))
                )
            )
            .border(1.dp, tint.copy(alpha = 0.35f), shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(tint.copy(alpha = 0.22f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                label,
                color = TextWhite,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}

// Used only inside the emerald card, so the text is always white
@Composable
fun MoneyChipPro(label: String, amount: String, icon: ImageVector, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(Color.White.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp)
            Text(amount, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

// ---------- Today's spending card (replaces the balance card) ----------

private fun expensesOn(
    transactions: List<ExpenseTransaction>,
    daysAgo: Int
): List<ExpenseTransaction> {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
    val from = BudgetState.startOfDay(cal.timeInMillis)
    val to = BudgetState.endOfDay(cal.timeInMillis)
    return transactions.filter { t ->
        val ms = txMillis(t)
        !t.isIncome && ms != null && ms in from..to
    }
}

@Composable
fun TodaySpendCard(transactions: List<ExpenseTransaction>) {
    val today = expensesOn(transactions, 0)
    val yesterday = expensesOn(transactions, 1)
    val todayTotal = today.sumOf { amountToDouble(it.amount) }
    val yesterdayTotal = yesterday.sumOf { amountToDouble(it.amount) }

    val compare = when {
        todayTotal == 0.0 && yesterdayTotal == 0.0 -> "No spending yet today"
        yesterdayTotal == 0.0 -> "Nothing was spent yesterday"
        todayTotal < yesterdayTotal -> "${rupees(yesterdayTotal - todayTotal)} less than yesterday"
        todayTotal > yesterdayTotal -> "${rupees(todayTotal - yesterdayTotal)} more than yesterday"
        else -> "Same as yesterday"
    }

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
                    "Today's spending",
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.weight(1f)
                )
                EyeToggle()
            }

            Spacer(modifier = Modifier.height(8.dp))

            CountUpMoney(todayTotal, 38.sp)

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    compare,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MoneyChipPro(
                    "Yesterday",
                    rupees(yesterdayTotal),
                    Icons.Rounded.History,
                    Color.White
                )


            }
        }
    }
}