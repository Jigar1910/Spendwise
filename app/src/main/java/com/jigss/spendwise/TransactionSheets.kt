package com.jigss.spendwise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------- shared small pieces ----------------

@Composable
private fun txFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextWhite,
    unfocusedTextColor = TextWhite,
    focusedBorderColor = AccentPurple,
    unfocusedBorderColor = GlassBorder,
    cursorColor = AccentPurple,
    focusedLabelColor = AccentText,
    unfocusedLabelColor = TextWhiteSoft,
    focusedPlaceholderColor = TextWhiteSoft,
    unfocusedPlaceholderColor = TextWhiteSoft
)

@Composable
private fun TxCatPick(cat: String, isSelected: Boolean, onClick: () -> Unit) {
    val tint = categoryTint(cat)
    Column(
        modifier = Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(tint.copy(alpha = if (isSelected) 0.28f else 0.12f), CircleShape)
                .border(
                    if (isSelected) 2.dp else 1.dp,
                    if (isSelected) tint else GlassBorder,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            CategoryIcon(cat, 24)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            cat,
            color = if (isSelected) TextWhite else TextWhiteSoft,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

// ---------------- details sheet ----------------

// ---------------- edit sheet ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTransactionSheet(
    tx: ExpenseTransaction,
    onDismiss: () -> Unit,
    onSave: (ExpenseTransaction) -> Unit
) {
    val context = LocalContext.current
    val original = remember { categoryFor(tx) }

    var title by remember { mutableStateOf(tx.title) }
    var amountText by remember {
        mutableStateOf(
            amountToDouble(tx.amount).let {
                if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()
            }
        )
    }
    var category by remember { mutableStateOf(original) }
    var millis by remember { mutableStateOf(txMillis(tx) ?: System.currentTimeMillis()) }
    var dateSet by remember { mutableStateOf(tx.time.isNotBlank()) }
    var timeTouched by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf(tx.note) }
    var error by remember { mutableStateOf("") }

    val dateFmt = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val tint = if (tx.isIncome) IncomeGreen else AccentText
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            Text("Edit transaction", color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Change any detail and save", color = TextWhiteSoft, fontSize = 14.sp)

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = amountText,
                onValueChange = { v ->
                    if (Regex("^\\d{0,9}(\\.\\d{0,2})?$").matches(v)) amountText = v
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                ),
                prefix = {
                    Text("₹", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = tint)
                },
                placeholder = { Text("0", fontSize = 34.sp, fontWeight = FontWeight.Bold) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(18.dp),
                colors = txFieldColors()
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (tx.isIncome) "From" else "Paid to") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = txFieldColors()
            )

            if (!tx.isIncome) {
                Spacer(modifier = Modifier.height(18.dp))
                Text("Category", color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PAYMENT_CATEGORIES.forEach { c ->
                        TxCatPick(cat = c, isSelected = category == c) { category = c }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text("Date and time", color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Overlay.copy(alpha = 0.05f))
                        .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                        .clickable {
                            val c = Calendar.getInstance()
                            c.timeInMillis = millis
                            val dialog = android.app.DatePickerDialog(
                                context,
                                { _, y, m, day ->
                                    val n = Calendar.getInstance()
                                    n.timeInMillis = millis
                                    n.set(y, m, day)
                                    millis = n.timeInMillis
                                    dateSet = true
                                    timeTouched = true
                                },
                                c.get(Calendar.YEAR),
                                c.get(Calendar.MONTH),
                                c.get(Calendar.DAY_OF_MONTH)
                            )
                            dialog.datePicker.maxDate = System.currentTimeMillis()
                            dialog.show()
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.CalendarToday,
                        contentDescription = null,
                        tint = AccentText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (dateSet) dateFmt.format(Date(millis)) else "Add date",
                        color = if (dateSet) TextWhite else TextWhiteSoft,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Overlay.copy(alpha = 0.05f))
                        .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                        .clickable {
                            val c = Calendar.getInstance()
                            c.timeInMillis = millis
                            android.app.TimePickerDialog(
                                context,
                                { _, h, min ->
                                    val n = Calendar.getInstance()
                                    n.timeInMillis = millis
                                    n.set(Calendar.HOUR_OF_DAY, h)
                                    n.set(Calendar.MINUTE, min)
                                    millis = n.timeInMillis
                                    dateSet = true
                                    timeTouched = true
                                },
                                c.get(Calendar.HOUR_OF_DAY),
                                c.get(Calendar.MINUTE),
                                false
                            ).show()
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = AccentText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (dateSet) timeFmt.format(Date(millis)) else "Add time",
                        color = if (dateSet) TextWhite else TextWhiteSoft,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(300) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp),
                label = { Text("Note (optional)") },
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                colors = txFieldColors()
            )

            if (error.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(error, color = ExpenseRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = {
                    val cleanTitle = title.trim().replace("|||", " ").replace("\n", " ")
                    val amt = amountText.toDoubleOrNull()

                    when {
                        cleanTitle.isBlank() -> error = "Name cannot be empty"
                        amt == null || amt <= 0 -> error = "Enter an amount above 0"
                        else -> {
                            val newAmount =
                                if (amt == amountToDouble(tx.amount)) tx.amount else amountLabel(amt)
                            val newCategory = when {
                                tx.isIncome -> tx.category
                                category == original -> tx.category
                                else -> category
                            }
                            val newTime = when {
                                !dateSet -> ""
                                !timeTouched -> tx.time
                                else -> SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())
                                    .format(Date(millis))
                            }
                            onSave(
                                tx.copy(
                                    title = cleanTitle,
                                    amount = newAmount,
                                    category = newCategory,
                                    time = newTime,
                                    note = note.trim()
                                )
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                )
            ) {
                Text("Save changes", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
