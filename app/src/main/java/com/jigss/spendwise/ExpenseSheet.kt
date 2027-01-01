package com.jigss.spendwise

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*

private const val AUTO = "Auto"

@Composable
private fun expenseFieldColors() = OutlinedTextFieldDefaults.colors(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseSheet(
    learned: Map<String, String> = emptyMap(),
    startWithCash: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (name: String, amount: Double, category: String, cash: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(AUTO) }
    var cash by remember { mutableStateOf(startWithCash) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val cleanName = name.trim().replace("|||", " ").replace("\n", " ")
    val amount = amountText.toDoubleOrNull() ?: 0.0
    val canSave = amount > 0 && cleanName.isNotBlank()

    // Your own earlier choice for this name comes first, then the word list
    val remembered = learned.entries
        .firstOrNull { it.key.trim().equals(cleanName, ignoreCase = true) }
        ?.value
    val detected = when {
        cleanName.isBlank() -> null
        remembered != null -> remembered
        else -> categoryOf(cleanName).takeIf { it != "Others" }
    }
    val shownCategory = if (selected == AUTO) detected else selected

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
            Text("Add expense", color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("What did you spend on?", color = TextWhiteSoft, fontSize = 14.sp)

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
                    Text("₹", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = ExpenseRed)
                },
                placeholder = { Text("0", fontSize = 34.sp, fontWeight = FontWeight.Bold) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(18.dp),
                colors = expenseFieldColors()
            )

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Name, with an icon that changes while typing ----
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Name") },
                placeholder = { Text("For example: Chai, Petrol, Kurti") },
                leadingIcon = {
                    Crossfade(
                        targetState = shownCategory,
                        animationSpec = tween(250),
                        label = "detectedIcon"
                    ) { cat ->
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(36.dp)
                                .background(
                                    (if (cat == null) AccentPurple else categoryTint(cat))
                                        .copy(alpha = 0.18f),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (cat == null) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = AccentText,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                CategoryIcon(cat, 20)
                            }
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = expenseFieldColors()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                when {
                    selected != AUTO -> "You picked $selected"
                    cleanName.isBlank() -> "The category is picked from the name"
                    remembered != null -> "$remembered, from your earlier choice"
                    detected != null -> "Looks like $detected"
                    else -> "Not sure about this one. Pick a category below."
                },
                color = if (shownCategory != null) AccentText else TextWhiteSoft,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .animateContentSize()
                    .padding(start = 4.dp)
            )

            Spacer(modifier = Modifier.height(18.dp))

            Text("Paid with", color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

            Spacer(modifier = Modifier.height(8.dp))

            PaidWithPicker(cash = cash, onChange = { cash = it })

            Spacer(modifier = Modifier.height(18.dp))

            Text("Category", color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                (listOf(AUTO) + PAYMENT_CATEGORIES).forEach { c ->
                    ExpenseCategoryPick(cat = c, isSelected = selected == c) { selected = c }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = {
                    // An empty category means the app decides it from the name
                    val category = if (selected == AUTO) remembered ?: "" else selected
                    onConfirm(cleanName, amount, category, cash)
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
                Text("Add expense", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ExpenseCategoryPick(cat: String, isSelected: Boolean, onClick: () -> Unit) {
    val tint = if (cat == AUTO) AccentText else categoryTint(cat)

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
            if (cat == AUTO) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                CategoryIcon(cat, 24)
            }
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
