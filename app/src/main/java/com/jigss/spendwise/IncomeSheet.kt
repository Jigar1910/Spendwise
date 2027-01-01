package com.jigss.spendwise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*

private val INCOME_SOURCES = listOf("Salary", "Pocket money", "Freelance", "Gift", "Refund")

@Composable
private fun incomeFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextWhite,
    unfocusedTextColor = TextWhite,
    focusedBorderColor = IncomeGreen,
    unfocusedBorderColor = GlassBorder,
    cursorColor = IncomeGreen,
    focusedLabelColor = IncomeGreen,
    unfocusedLabelColor = TextWhiteSoft,
    focusedPlaceholderColor = TextWhiteSoft,
    unfocusedPlaceholderColor = TextWhiteSoft
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomeSheet(
    title: String = "Add Income",
    nameLabel: String? = "Source (for example Salary)",
    confirmLabel: String = "Add Income",
    onDismiss: () -> Unit,
    onConfirm: (String, Double) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var amountText by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    val amount = amountText.toDoubleOrNull() ?: 0.0
    val canSave = amount > 0 && (nameLabel == null || name.isNotBlank())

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
            Text(
                title,
                color = TextWhite,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "How much did you receive?",
                color = TextWhiteSoft,
                fontSize = 14.sp
            )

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
                    Text(
                        "₹",
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = IncomeGreen
                    )
                },
                placeholder = {
                    Text("0", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(18.dp),
                colors = incomeFieldColors()
            )

            if (nameLabel != null) {
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(nameLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = incomeFieldColors()
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    INCOME_SOURCES.forEach { s ->
                        val isSelected = name.trim().equals(s, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isSelected) IncomeGreen
                                    else IncomeGreen.copy(alpha = 0.12f)
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) IncomeGreen else GlassBorder,
                                    RoundedCornerShape(50)
                                )
                                .clickable { name = s }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        ) {
                            Text(
                                s,
                                color = if (isSelected) Color.White else TextWhite,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = {
                    if (canSave) onConfirm(name.trim(), amount)
                },
                enabled = canSave,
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
                Text(
                    confirmLabel,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

