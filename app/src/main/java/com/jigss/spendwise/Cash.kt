package com.jigss.spendwise

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jigss.spendwise.data.AppDatabase
import com.jigss.spendwise.data.CashMove
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.roundToLong

// ---------------- the calculation ----------------

// "Rs.2000 withdrawn from A/c at ATM" is money that moved to your hand, not an expense
private val withdrawWords = Regex(
    """\b(?:withdrawn|withdrawal|withdrew|cash\s*wdl|nfs\s*cash|atm\s*wdl|wdl)\b""",
    RegexOption.IGNORE_CASE
)
private val upiWord = Regex("""\bupi\b""", RegexOption.IGNORE_CASE)

fun isCashWithdrawal(message: String, isIncome: Boolean): Boolean =
    !isIncome && withdrawWords.containsMatchIn(message) && !upiWord.containsMatchIn(message)

private fun paiseOf(t: ExpenseTransaction): Long = (amountToDouble(t.amount) * 100).roundToLong()

// Cash added, plus income in cash, minus everything paid in cash
internal fun cashInHand(moves: List<CashMove>, transactions: List<ExpenseTransaction>): Long =
    moves.sumOf { it.amountPaise } + transactions.filter { it.cash }
        .sumOf { if (it.isIncome) paiseOf(it) else -paiseOf(it) }

// ---------------- saved on the phone ----------------

object CashStore {
    // Goes up after every change, so an open screen loads the list again
    val changes = MutableStateFlow(0)

    suspend fun all(context: Context): List<CashMove> = withContext(Dispatchers.IO) {
        AppDatabase.get(context).cashMoveDao().getAll()
    }

    suspend fun add(context: Context, paise: Long, note: String, dateMillis: Long) {
        withContext(Dispatchers.IO) {
            AppDatabase.get(context).cashMoveDao()
                .save(CashMove(TransactionStore.newId(), paise, note, dateMillis))
        }
        changes.update { it + 1 }
    }

    suspend fun delete(context: Context, id: Long) {
        withContext(Dispatchers.IO) { AppDatabase.get(context).cashMoveDao().delete(id) }
        changes.update { it + 1 }
    }

    suspend fun clear(context: Context) {
        withContext(Dispatchers.IO) { AppDatabase.get(context).cashMoveDao().deleteAll() }
        changes.update { it + 1 }
    }
}

// ---------------- Online or Cash, used when an expense is added ----------------

@Composable
fun PaidWithPicker(cash: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Overlay.copy(alpha = 0.08f))
            .padding(4.dp)
    ) {
        listOf("Online" to false, "Cash" to true).forEach { (label, value) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (cash == value) AccentPurple else Color.Transparent)
                    .clickable { onChange(value) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (cash == value) Color.White else TextWhiteSoft,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ---------------- the Cash tab in All spends ----------------

private class CashRow(
    val id: Long,
    val title: String,
    val date: Long,
    val paise: Long,
    val tx: ExpenseTransaction?,
    val move: CashMove?
)

private fun signed(paise: Long): String =
    (if (paise < 0) "−" else "+") + amountLabel(kotlin.math.abs(paise) / 100.0)

@Composable
fun CashTab(
    transactions: List<ExpenseTransaction>,
    onOpen: (ExpenseTransaction) -> Unit,
    onSpend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val changes by CashStore.changes.collectAsState()
    var moves by remember { mutableStateOf<List<CashMove>?>(null) }
    var adding by remember { mutableStateOf(false) }
    var setting by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<CashMove?>(null) }

    LaunchedEffect(changes) { moves = CashStore.all(context) }

    val list = moves ?: return
    val inHand = cashInHand(list, transactions)
    val month = Calendar.getInstance()
    val spentThisMonth = transactions.filter { t ->
        t.cash && !t.isIncome && txMillis(t)?.let { ms ->
            val c = Calendar.getInstance().apply { timeInMillis = ms }
            c.get(Calendar.YEAR) == month.get(Calendar.YEAR) &&
                    c.get(Calendar.MONTH) == month.get(Calendar.MONTH)
        } == true
    }.sumOf { amountToDouble(it.amount) }

    val rows = (transactions.filter { it.cash }.map {
        CashRow(it.id, it.title, txMillis(it) ?: 0L, if (it.isIncome) paiseOf(it) else -paiseOf(it), it, null)
    } + list.map {
        CashRow(it.id, it.note, it.dateMillis, it.amountPaise, null, it)
    }).sortedWith(compareByDescending<CashRow> { it.date }.thenByDescending { it.id })

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 140.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Cash in hand",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    EyeToggle()
                }
                Text(
                    maskIf(amountLabel(inHand.coerceAtLeast(0L) / 100.0)),
                    color = Color.White,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    if (inHand < 0) "You spent more cash than you added. Tap Correct to fix it."
                    else "Spent in cash this month: ${rupees(spentThisMonth)}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CashButton("Spent cash", Icons.Rounded.Remove, true, Modifier.weight(1f), onSpend)
                CashButton("Add cash", Icons.Rounded.Add, false, Modifier.weight(1f)) { adding = true }
            }
            TextButton(onClick = { setting = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Correct the amount", color = TextWhiteSoft, fontSize = 13.sp)
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (rows.isEmpty()) {
            item {
                Text(
                    "Add the cash you have now. Then every time you pay in cash, add it here.",
                    color = TextWhiteSoft,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp)
                )
            }
        }

        items(rows, key = { it.id }) { r ->
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { if (r.tx != null) onOpen(r.tx) else removing = r.move }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    val cat = r.tx?.let { if (it.isIncome) "Income" else categoryFor(it) }
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(
                                (if (cat == null) IncomeGreen else categoryTint(cat)).copy(alpha = 0.18f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (cat != null) CategoryIcon(cat, 24)
                        else Icon(
                            Icons.Rounded.Payments,
                            contentDescription = null,
                            tint = IncomeGreen,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            r.title,
                            color = TextWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (r.date > 0) Text(timeLabel(r.date), color = TextWhiteSoft, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        maskIf(signed(r.paise)),
                        color = if (r.paise < 0) TextWhite else IncomeGreen,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (adding) {
        CashDialog(
            title = "Add cash",
            text = "From an ATM, from home, or cash you already have. It is not counted as income.",
            start = "",
            allowZero = false,
            onDismiss = { adding = false }
        ) { paise ->
            adding = false
            scope.launch { CashStore.add(context, paise, "Cash added", System.currentTimeMillis()) }
        }
    }

    if (setting) {
        CashDialog(
            title = "Correct the amount",
            text = "Count your cash and write how much you have right now.",
            start = "",
            allowZero = true,
            onDismiss = { setting = false }
        ) { paise ->
            setting = false
            val change = paise - inHand
            if (change != 0L) {
                scope.launch {
                    CashStore.add(context, change, "Correction", System.currentTimeMillis())
                }
            }
        }
    }

    removing?.let { move ->
        CashBox(onDismiss = { removing = null }) {
            Text(
                "Remove this entry?",
                color = TextWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "${move.note}, ${signed(move.amountPaise)}. Your cash in hand will change.",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            CashChoices("Remove", ExpenseRed, true, { removing = null }) {
                removing = null
                scope.launch { CashStore.delete(context, move.id) }
            }
        }
    }
}

// ---------------- small pieces ----------------

@Composable
private fun CashButton(
    text: String,
    icon: ImageVector,
    main: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (main) AccentPurple else Overlay.copy(alpha = 0.10f),
            contentColor = if (main) Color.White else TextWhite
        )
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CashBox(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .padding(22.dp),
            content = content
        )
    }
}

@Composable
private fun CashChoices(
    yes: String,
    color: Color,
    enabled: Boolean,
    onNo: () -> Unit,
    onYes: () -> Unit
) {
    Spacer(modifier = Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onNo, modifier = Modifier.weight(1f)) {
            Text("Cancel", color = TextWhiteSoft)
        }
        Button(
            onClick = onYes,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = color,
                contentColor = Color.White,
                disabledContainerColor = color.copy(alpha = 0.4f),
                disabledContentColor = Color.White
            )
        ) {
            Text(yes, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CashDialog(
    title: String,
    text: String,
    start: String,
    allowZero: Boolean,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit
) {
    var amount by remember { mutableStateOf(start) }
    val value = amount.toDoubleOrNull()
    val ok = value != null && (value > 0 || allowZero)

    CashBox(onDismiss) {
        Text(title, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))
        Text(text, color = TextWhiteSoft, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = { if (Regex("^\\d{0,8}(\\.\\d{0,2})?$").matches(it)) amount = it },
            label = { Text("Amount in ₹") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                focusedBorderColor = AccentPurple,
                unfocusedBorderColor = GlassBorder,
                focusedLabelColor = AccentText,
                unfocusedLabelColor = TextWhiteSoft,
                cursorColor = AccentPurple
            ),
            modifier = Modifier.fillMaxWidth()
        )
        CashChoices("Save", AccentPurple, ok, onDismiss) {
            onSave(((value ?: 0.0) * 100).roundToLong())
        }
    }
}
