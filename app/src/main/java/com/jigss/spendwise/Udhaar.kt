package com.jigss.spendwise

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.jigss.spendwise.data.UdhaarEntry
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong

// Udhaar: money you lent or borrowed. It never touches your spending, income or budget.
// It is saved only on this phone.

// ---------------- the calculation ----------------

// sign: +1 when the person owes you more after it, -1 when they owe you less
enum class UdhaarKind(val label: String, val sign: Int) {
    GAVE("You gave", 1),
    GOT_BACK("You got back", -1),
    TOOK("You took", -1),
    PAID_BACK("You paid back", 1)
}

private fun kindOf(e: UdhaarEntry): UdhaarKind =
    UdhaarKind.entries.firstOrNull { it.name == e.kind } ?: UdhaarKind.GAVE

internal fun signedPaise(e: UdhaarEntry): Long = e.amountPaise * kindOf(e).sign

// balance: more than 0 means they owe you, less than 0 means you owe them
class UdhaarPerson(val name: String, val balance: Long, val entries: List<UdhaarEntry>)

private fun personKey(name: String) = name.trim().lowercase()

internal fun udhaarPeople(entries: List<UdhaarEntry>): List<UdhaarPerson> =
    entries.groupBy { personKey(it.person) }
        .map { (_, list) ->
            UdhaarPerson(
                list.first().person,
                list.sumOf { signedPaise(it) },
                list.sortedWith(compareByDescending<UdhaarEntry> { it.dateMillis }.thenByDescending { it.id })
            )
        }
        .sortedWith(
            compareByDescending<UdhaarPerson> { it.balance != 0L }
                .thenByDescending { abs(it.balance) }
        )

// ---------------- saved on the phone ----------------

object UdhaarStore {
    // Goes up after every change, so an open screen loads the list again
    val changes = MutableStateFlow(0)

    suspend fun all(context: Context): List<UdhaarEntry> = withContext(Dispatchers.IO) {
        AppDatabase.get(context).udhaarDao().getAll()
    }

    suspend fun add(
        context: Context,
        person: String,
        kind: UdhaarKind,
        paise: Long,
        note: String,
        cash: Boolean,
        dateMillis: Long
    ) {
        // Keep the spelling that was used the first time for this person
        val known = all(context).firstOrNull { personKey(it.person) == personKey(person) }?.person
        val e = UdhaarEntry(
            TransactionStore.newId(), known ?: person.trim(), kind.name, paise, note.trim(), dateMillis, cash
        )
        withContext(Dispatchers.IO) {
            val db = AppDatabase.get(context)
            db.runInTransaction(Runnable {
                db.udhaarDao().save(e)
                // Cash also leaves or enters your hand. Both rows have the same id.
                if (cash) {
                    db.cashMoveDao().save(
                        CashMove(e.id, -signedPaise(e), "Udhaar: ${kind.label.lowercase()}, ${e.person}", dateMillis)
                    )
                }
            })
        }
        changes.update { it + 1 }
        if (cash) CashStore.changes.update { it + 1 }
    }

    suspend fun delete(context: Context, e: UdhaarEntry) {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.get(context)
            db.runInTransaction(Runnable {
                db.udhaarDao().delete(e.id)
                if (e.cash) db.cashMoveDao().delete(e.id)
            })
        }
        changes.update { it + 1 }
        if (e.cash) CashStore.changes.update { it + 1 }
    }

    suspend fun clear(context: Context) {
        withContext(Dispatchers.IO) { AppDatabase.get(context).udhaarDao().deleteAll() }
        changes.update { it + 1 }
    }
}

// ---------------- the page ----------------

// What the entry box starts with
private class NewEntry(val kind: UdhaarKind, val person: String, val paise: Long, val most: Long?)

private fun money(paise: Long): String = amountLabel(abs(paise) / 100.0)

private fun remind(context: Context, p: UdhaarPerson) {
    val text = "Hi ${p.name}, a small reminder: ${money(p.balance)} is still to be returned. " +
            "Please send it when you can. Thank you!"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Send reminder"))
}

@Composable
fun UdhaarScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val changes by UdhaarStore.changes.collectAsState()
    var entries by remember { mutableStateOf<List<UdhaarEntry>?>(null) }
    var openName by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<NewEntry?>(null) }
    var removing by remember { mutableStateOf<UdhaarEntry?>(null) }
    var celebrate by remember { mutableStateOf(false) }

    LaunchedEffect(changes) { entries = UdhaarStore.all(context) }

    val people = udhaarPeople(entries ?: emptyList())
    // Null again when the last entry of this person was removed
    val open = openName?.let { n -> people.firstOrNull { personKey(it.name) == personKey(n) } }
    val goBack = { if (open != null) openName = null else onBack() }
    BackHandler(onBack = goBack)

    if (open != null) {
        MoneyPage(title = open.name, onBack = goBack) {
            PersonPage(
                p = open,
                onRemind = { remind(context, open) },
                onAdd = { kind, paise, most -> adding = NewEntry(kind, open.name, paise, most) },
                onRemove = { removing = it }
            )
        }
    } else {
        MoneyPage(title = "Udhaar", onBack = goBack) {
            val toGet = people.filter { it.balance > 0 }.sumOf { it.balance }
            val toGive = -people.filter { it.balance < 0 }.sumOf { it.balance }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "You will get back",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    EyeToggle()
                }
                Text(maskIf(money(toGet)), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "You have to give: ${maskIf(money(toGive))}",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UdhaarButton("I gave", true, Modifier.weight(1f)) {
                    adding = NewEntry(UdhaarKind.GAVE, "", 0L, null)
                }
                UdhaarButton("I took", false, Modifier.weight(1f)) {
                    adding = NewEntry(UdhaarKind.TOOK, "", 0L, null)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            if (entries != null && people.isEmpty()) {
                SoftText("Gave money to a friend, or took some? Write it here. It is not counted as spending or income.")
            }
            people.forEach { p ->
                PersonRow(p) { openName = p.name }
                Spacer(modifier = Modifier.height(8.dp))
            }
            SoftText("Udhaar is saved only on this phone. It is not in the online backup.")
        }
    }

    adding?.let { n ->
        UdhaarDialog(
            kind = n.kind,
            person = n.person,
            paise = n.paise,
            most = n.most,
            names = people.map { it.name },
            askCash = true,
            onDismiss = { adding = null }
        ) { person, kind, paise, note, cash ->
            adding = null
            // Everything was returned
            if (n.most != null && paise == n.most) celebrate = true
            scope.launch {
                UdhaarStore.add(context, person, kind, paise, note, cash, System.currentTimeMillis())
            }
        }
    }

    if (celebrate) Confetti(onEnd = { celebrate = false })

    removing?.let { e ->
        UdhaarBox(onDismiss = { removing = null }) {
            Text("Remove this entry?", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "${kindOf(e).label} ${maskIf(money(e.amountPaise))}. The total with ${e.person} will change." +
                        if (e.cash) " Your cash in hand will change too." else "",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            UdhaarChoices("Remove", ExpenseRed, true, { removing = null }) {
                removing = null
                scope.launch { UdhaarStore.delete(context, e) }
            }
        }
    }
}

@Composable
private fun PersonRow(p: UdhaarPerson, onClick: () -> Unit) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (p.balance < 0) ExpenseRed else IncomeGreen
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(tint.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(p.name.take(1).uppercase(), color = tint, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    p.name,
                    color = TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    when {
                        p.balance > 0 -> "Will give you"
                        p.balance < 0 -> "You have to give"
                        else -> "All settled"
                    },
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (p.balance != 0L) {
                Text(maskIf(money(p.balance)), color = tint, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PersonPage(
    p: UdhaarPerson,
    onRemind: () -> Unit,
    onAdd: (UdhaarKind, Long, Long?) -> Unit,
    onRemove: (UdhaarEntry) -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                when {
                    p.balance > 0 -> "${p.name} will give you"
                    p.balance < 0 -> "You have to give ${p.name}"
                    else -> "Nothing is left to pay"
                },
                color = TextWhiteSoft,
                fontSize = 14.sp
            )
            Text(
                maskIf(money(p.balance)),
                color = if (p.balance < 0) ExpenseRed else IncomeGreen,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
    Spacer(modifier = Modifier.height(12.dp))

    if (p.balance > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UdhaarButton("Got money back", true, Modifier.weight(1f)) {
                onAdd(UdhaarKind.GOT_BACK, p.balance, p.balance)
            }
            UdhaarButton("Remind", false, Modifier.weight(1f), onRemind)
        }
        Spacer(modifier = Modifier.height(10.dp))
    } else if (p.balance < 0) {
        UdhaarButton("I paid back", true, Modifier.fillMaxWidth()) {
            onAdd(UdhaarKind.PAID_BACK, -p.balance, -p.balance)
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        UdhaarButton("I gave more", false, Modifier.weight(1f)) { onAdd(UdhaarKind.GAVE, 0L, null) }
        UdhaarButton("I took more", false, Modifier.weight(1f)) { onAdd(UdhaarKind.TOOK, 0L, null) }
    }
    Spacer(modifier = Modifier.height(18.dp))

    p.entries.forEach { e ->
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .clickable { onRemove(e) }
        ) {
            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        kindOf(e).label + if (e.cash) " in cash" else "",
                        color = TextWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        timeLabel(e.dateMillis) + if (e.note.isBlank()) "" else " · ${e.note}",
                        color = TextWhiteSoft,
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(maskIf(money(e.amountPaise)), color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
    SoftText("To remove a wrong entry, tap it.")
}

// ---------------- the box to write an entry ----------------

// kinds: more than one shows a choice, used for a payment found in a bank message
@Composable
fun UdhaarDialog(
    kind: UdhaarKind,
    person: String,
    paise: Long,
    most: Long?,
    names: List<String>,
    askCash: Boolean,
    kinds: List<UdhaarKind> = listOf(kind),
    fixedAmount: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (person: String, kind: UdhaarKind, paise: Long, note: String, cash: Boolean) -> Unit
) {
    var picked by remember { mutableStateOf(kind) }
    var name by remember { mutableStateOf(person) }
    var amount by remember {
        mutableStateOf(
            when {
                paise <= 0 -> ""
                paise % 100 == 0L -> "${paise / 100}"
                else -> "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"
            }
        )
    }
    var note by remember { mutableStateOf("") }
    var cash by remember { mutableStateOf(false) }

    val value = ((amount.toDoubleOrNull() ?: 0.0) * 100).roundToLong()
    val tooMuch = most != null && value > most

    UdhaarBox(onDismiss) {
        Text(
            when (picked) {
                UdhaarKind.GAVE -> "I gave udhaar"
                UdhaarKind.TOOK -> "I took udhaar"
                UdhaarKind.GOT_BACK -> "I got money back"
                UdhaarKind.PAID_BACK -> "I paid back"
            },
            color = TextWhite,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(14.dp))
        if (kinds.size > 1) {
            NameChips(kinds.map { it.label }, picked.label) { label ->
                picked = kinds.first { it.label == label }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        if (person.isBlank() || kinds.size > 1) {
            UdhaarField(name, { name = it.take(40) }, "Name of the person")
            val others = names.filter { personKey(it) != personKey(name) }
            if (others.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                NameChips(others, null) { name = it }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        if (fixedAmount) {
            Text(money(paise), color = TextWhite, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        } else {
            UdhaarField(
                amount,
                { if (Regex("^\\d{0,8}(\\.\\d{0,2})?$").matches(it)) amount = it },
                "Amount in ₹",
                KeyboardType.Decimal
            )
        }
        if (tooMuch) {
            Text(
                "Only ${maskIf(money(most ?: 0L))} is left.",
                color = ExpenseRed,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        UdhaarField(note, { note = it.take(80) }, "Note (you can skip it)")
        if (askCash) {
            Spacer(modifier = Modifier.height(12.dp))
            PaidWithPicker(cash = cash, onChange = { cash = it })
        }
        UdhaarChoices("Save", AccentPurple, name.isNotBlank() && value > 0 && !tooMuch, onDismiss) {
            onSave(name.trim(), picked, value, note, cash)
        }
    }
}

// Asks who it was, for a payment found in a bank message
@Composable
fun UdhaarFromPayment(
    paise: Long,
    isIncome: Boolean,
    person: String,
    onDismiss: () -> Unit,
    onSave: (person: String, kind: UdhaarKind, paise: Long, note: String) -> Unit
) {
    val context = LocalContext.current
    var names by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { names = udhaarPeople(UdhaarStore.all(context)).map { it.name } }
    val kinds =
        if (isIncome) listOf(UdhaarKind.GOT_BACK, UdhaarKind.TOOK)
        else listOf(UdhaarKind.GAVE, UdhaarKind.PAID_BACK)
    UdhaarDialog(
        kind = kinds.first(),
        person = person,
        paise = paise,
        most = null,
        names = names,
        askCash = false,
        kinds = kinds,
        fixedAmount = true,
        onDismiss = onDismiss
    ) { who, kind, amount, note, _ -> onSave(who, kind, amount, note) }
}

// ---------------- small pieces ----------------

@Composable
private fun SoftText(text: String) {
    Text(
        text,
        color = TextWhiteSoft,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
private fun NameChips(names: List<String>, selected: String?, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        names.forEach { n ->
            val on = n == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) AccentPurple else Overlay.copy(alpha = 0.10f))
                    .clickable { onPick(n) }
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(n, color = if (on) Color.White else TextWhite, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun UdhaarButton(text: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (main) AccentPurple else Overlay.copy(alpha = 0.10f),
            contentColor = if (main) Color.White else TextWhite
        )
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun UdhaarBox(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            content = content
        )
    }
}

@Composable
private fun UdhaarChoices(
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
private fun UdhaarField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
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
}