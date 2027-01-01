package com.jigss.spendwise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetSheet(
    initialAmount: Double,
    transactions: List<ExpenseTransaction> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (Double, Long, Long) -> Unit
) {
    val context = LocalContext.current
    var amountText by remember { mutableStateOf(initialAmount.toLong().toString()) }
    var start by remember { mutableStateOf(BudgetState.startMillis) }
    var end by remember { mutableStateOf(BudgetState.endMillis) }
    val fmt = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val amount = amountText.toDoubleOrNull() ?: 0.0
    val datesOk = end > start
    val days = ((end - start) / 86_400_000.0).roundToInt().coerceAtLeast(1)
    val month = remember { BudgetState.monthRange() }
    val next30 = remember { BudgetState.nextDaysRange(30) }

    fun pickDate(current: Long, onPicked: (Long) -> Unit) {
        val c = Calendar.getInstance()
        c.timeInMillis = current
        android.app.DatePickerDialog(
            context,
            { _, y, m, d ->
                val n = Calendar.getInstance()
                n.set(y, m, d)
                onPicked(n.timeInMillis)
            },
            c.get(Calendar.YEAR),
            c.get(Calendar.MONTH),
            c.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PanelColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text("Your budget", color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("See how it is going, or change it", color = TextWhiteSoft, fontSize = 14.sp)

            Spacer(modifier = Modifier.height(16.dp))

            // ---- Current budget ----
            BudgetCard(
                spent = BudgetState.spentIn(transactions),
                budget = initialAmount
            )

            Spacer(modifier = Modifier.height(24.dp))

            // ---- Change budget ----
            Text("Change budget", color = TextWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold)

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = amountText,
                onValueChange = { v ->
                    if (Regex("^\\d{0,9}(\\.\\d{0,2})?$").matches(v)) amountText = v
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                ),
                prefix = {
                    Text("₹", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = AccentText)
                },
                placeholder = { Text("0", fontSize = 32.sp, fontWeight = FontWeight.Bold) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite,
                    focusedBorderColor = AccentPurple,
                    unfocusedBorderColor = GlassBorder,
                    cursorColor = AccentPurple,
                    focusedPlaceholderColor = TextWhiteSoft,
                    unfocusedPlaceholderColor = TextWhiteSoft
                )
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PeriodChip("This month", start == month.first && end == month.second) {
                    start = month.first
                    end = month.second
                }
                PeriodChip("Next 30 days", start == next30.first && end == next30.second) {
                    start = next30.first
                    end = next30.second
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DateBox("From", fmt.format(start), Modifier.weight(1f)) {
                    pickDate(start) { start = BudgetState.startOfDay(it) }
                }
                DateBox("To", fmt.format(end), Modifier.weight(1f)) {
                    pickDate(end) { end = BudgetState.endOfDay(it) }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!datesOk) {
                Text(
                    "The end date must be after the start date.",
                    color = ExpenseRed,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            } else if (amount > 0) {
                Text(
                    "That is ${rupees(floor(amount / days))} a day for $days days. You get a warning at 80% and 100%.",
                    color = TextWhiteSoft,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = { onSave(amount, start, end) },
                enabled = amount > 0 && datesOk,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White,
                    disabledContainerColor = AccentPurple.copy(alpha = 0.35f),
                    disabledContentColor = Color.White.copy(alpha = 0.7f)
                )
            ) {
                Text("Save budget", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PeriodChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) AccentPurple else AccentPurple.copy(alpha = 0.10f))
            .border(
                1.dp,
                if (selected) AccentPurple else GlassBorder,
                RoundedCornerShape(50)
            )
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text,
            color = if (selected) Color.White else TextWhite,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun DateBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Overlay.copy(alpha = 0.05f))
            .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(14.dp)
    ) {
        Text(label, color = TextWhiteSoft, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, color = TextWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}