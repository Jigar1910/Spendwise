package com.jigss.spendwise

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

val USER_PHONE_KEY = stringPreferencesKey("user_phone")

private data class WeekData(
    val weeksAgo: Int,
    val label: String,
    val spent: Double,
    val income: Double
)

private val faqs = listOf(
    "How do I add an expense?" to
            "Tap the + button in the bottom bar and type an amount and a name. Spendwise suggests the category, and you can change it.",
    "What is Personal use?" to
            "A default category for payments you do not want to sort. You can pick another category any time you confirm a payment.",
    "How does Spendwise remember categories?" to
            "When you confirm a payment with a category, the same receiver gets that category pre-selected next time.",
    "How do I delete a transaction?" to
            "Tap the transaction, press Delete, and confirm. Your totals update by themselves, and you can undo for a few seconds.",
    "What happens if I change my phone?" to
            "Log in with the same Google account on the new phone. Your transactions and budget come back. Photos stay on the old phone.",
    "Where is my data stored?" to
            "On your phone. If you log in with Google, a backup of your transactions and budget is also kept online. Bank messages, account numbers and photos are never uploaded. Splits stay on your phone, but the text you give to the AI in Split is sent to Google.",
    "Why are some weeks empty in the summary?" to
            "Only transactions with a saved date count in the weekly charts. Open a transaction and tap Edit to add its date."
)

// ---------------- helpers ----------------

private fun hubAmount(text: String): Double =
    text.replace("₹", "").replace(",", "").trim().toDoubleOrNull() ?: 0.0

private fun hubCompact(v: Double): String =
    if (PrivacyState.hidden) "•" else if (v >= 1000) String.format(Locale.US, "%.1fk", v / 1000) else v.toInt().toString()

private fun hubDate(t: ExpenseTransaction): Calendar? =
    txMillis(t)?.let { ms -> Calendar.getInstance().apply { timeInMillis = ms } }

private fun weekStartMillis(source: Calendar): Long {
    val c = source.clone() as Calendar
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    val daysFromMonday = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
    c.add(Calendar.DAY_OF_YEAR, -daysFromMonday)
    return c.timeInMillis
}

private fun weekIndexOf(t: ExpenseTransaction, currentWeekStart: Long): Int? {
    val d = hubDate(t) ?: return null
    val diff = currentWeekStart - weekStartMillis(d)
    return (diff / (7 * 86_400_000.0)).roundToInt()
}

private fun safeCell(text: String): String {
    val first = text.firstOrNull()
    val guarded = if (first != null && first in "=+-@") "'$text" else text
    return "\"" + guarded.replace("\"", "\"\"") + "\""
}

private fun buildCsv(list: List<ExpenseTransaction>): String {
    val sb = StringBuilder()
    sb.append("\uFEFF")
    sb.append("Date and time,Name,Type,Category,Paid with,Amount (INR),Message\n")
    list.forEach { t ->
        val cat = if (t.isIncome) "Income" else categoryFor(t)
        sb.append(safeCell(t.time.ifBlank { "Not saved" })).append(',')
        sb.append(safeCell(t.title)).append(',')
        sb.append(if (t.isIncome) "Income" else "Expense").append(',')
        sb.append(safeCell(cat)).append(',')
        sb.append(if (t.cash) "Cash" else "Online").append(',')
        sb.append(hubAmount(t.amount)).append(',')
        sb.append(safeCell(t.message)).append('\n')
    }
    return sb.toString()
}

private fun writePdf(out: OutputStream, userName: String, list: List<ExpenseTransaction>) {
    val doc = PdfDocument()
    val pageW = 595
    val pageH = 842

    val normal = Paint().apply {
        isAntiAlias = true
        color = 0xFF222222.toInt()
        textSize = 10f
    }
    val bold = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
    val title = Paint(bold).apply { textSize = 20f }
    val right = Paint(normal).apply { textAlign = Paint.Align.RIGHT }
    val rightBold = Paint(bold).apply { textAlign = Paint.Align.RIGHT }
    val grey = Paint(normal).apply { color = 0xFF777777.toInt() }
    val line = Paint().apply {
        color = 0xFFDDDDDD.toInt()
        strokeWidth = 1f
    }

    var pageNumber = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
    var canvas = page.canvas
    var y = 56f

    canvas.drawText("Spendwise statement", 40f, y, title)
    y += 22f
    if (userName.isNotBlank()) {
        canvas.drawText("For: $userName", 40f, y, normal)
        y += 14f
    }
    canvas.drawText(
        "Generated: " + SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault()).format(Date()),
        40f, y, grey
    )
    y += 22f

    val spent = list.filter { !it.isIncome }.sumOf { hubAmount(it.amount) }
    val income = list.filter { it.isIncome }.sumOf { hubAmount(it.amount) }
    canvas.drawText("Transactions: ${list.size}", 40f, y, normal)
    canvas.drawText("Total spent: ${amountLabel(spent).replace("₹", "Rs ")}", 200f, y, normal)
    canvas.drawText("Total income: ${amountLabel(income).replace("₹", "Rs ")}", 380f, y, normal)
    y += 14f
    val spentCash = list.filter { !it.isIncome && it.cash }.sumOf { hubAmount(it.amount) }
    canvas.drawText("In cash: ${amountLabel(spentCash).replace("₹", "Rs ")}", 200f, y, grey)
    canvas.drawText("Online: ${amountLabel(spent - spentCash).replace("₹", "Rs ")}", 380f, y, grey)
    y += 26f

    fun drawHeader() {
        canvas.drawText("Date", 40f, y, bold)
        canvas.drawText("Name", 150f, y, bold)
        canvas.drawText("Category", 305f, y, bold)
        canvas.drawText("Paid with", 405f, y, bold)
        canvas.drawText("Amount", 555f, y, rightBold)
        y += 6f
        canvas.drawLine(40f, y, 555f, y, line)
        y += 16f
    }
    drawHeader()

    list.forEach { t ->
        if (y > pageH - 50f) {
            doc.finishPage(page)
            pageNumber += 1
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
            canvas = page.canvas
            y = 56f
            drawHeader()
        }

        val cat = if (t.isIncome) "Income" else categoryFor(t)
        canvas.drawText(t.time.ifBlank { "-" }.take(20), 40f, y, normal)
        canvas.drawText(t.title.take(24), 150f, y, normal)
        canvas.drawText(cat.take(16), 305f, y, normal)
        canvas.drawText(if (t.cash) "Cash" else "Online", 405f, y, normal)
        val amt = (if (t.isIncome) "+ " else "- ") + t.amount.replace("₹", "Rs ")
        canvas.drawText(amt, 555f, y, right)
        y += 18f
    }

    doc.finishPage(page)
    doc.writeTo(out)
    doc.close()
}

private fun saveToUri(context: Context, uri: Uri, write: (OutputStream) -> Unit): Boolean {
    return try {
        val out = context.contentResolver.openOutputStream(uri) ?: return false
        out.use { write(it) }
        true
    } catch (e: Exception) {
        false
    }
}

// ---------------- screen ----------------

@Composable
fun MyHubScreen(
    transactions: List<ExpenseTransaction>,
    onOpen: (ExpenseTransaction) -> Unit = {},
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf("") }

    var showPhoneSheet by remember { mutableStateOf(false) }
    var showPrefs by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showFaq by remember { mutableStateOf(false) }
    var openFaq by remember { mutableStateOf(-1) }
    var selectedWeek by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(context) {
        val p = context.dataStore.data.first()
        name = p[USER_NAME_KEY] ?: ""
        phone = p[USER_PHONE_KEY] ?: ""
        bank = p[USER_BANK_KEY] ?: ""
        last4 = p[USER_LAST4_KEY] ?: ""
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val ok = saveToUri(context, uri) { out ->
                out.write(buildCsv(transactions).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(
                context,
                if (ok) "Statement saved" else "Could not save the file",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            val ok = saveToUri(context, uri) { out -> writePdf(out, name, transactions) }
            Toast.makeText(
                context,
                if (ok) "Statement saved" else "Could not save the file",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // weekly numbers (weeks run Monday to Sunday)
    val currentWeekStart = weekStartMillis(Calendar.getInstance())
    val spentByWeek = DoubleArray(4)
    val incomeByWeek = DoubleArray(4)
    transactions.forEach { t ->
        val idx = weekIndexOf(t, currentWeekStart)
        if (idx != null && idx in 0..3) {
            val a = hubAmount(t.amount)
            if (t.isIncome) incomeByWeek[idx] += a else spentByWeek[idx] += a
        }
    }
    val labels = listOf("This week", "Last week", "2 wks ago", "3 wks ago")
    val weeks = (3 downTo 0).map {
        WeekData(it, labels[it], spentByWeek[it], incomeByWeek[it])
    }

    val lastWeekSpent = spentByWeek[1]
    val prevWeekSpent = spentByWeek[2]
    val change =
        if (prevWeekSpent > 0) ((lastWeekSpent - prevWeekSpent) / prevWeekSpent * 100).toInt() else null
    val lastWeekTop = transactions
        .filter { !it.isIncome && weekIndexOf(it, currentWeekStart) == 1 }
        .groupBy { categoryFor(it) }
        .map { (n, items) -> n to items.sumOf { hubAmount(it.amount) } }
        .maxByOrNull { it.second }

    val topSpends = transactions
        .filter { !it.isIncome }
        .sortedByDescending { hubAmount(it.amount) }
        .take(5)

    HubBackground {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            HubTitle("My Hub", "You and your money, in one place", onBack)

            Spacer(modifier = Modifier.height(18.dp))

            // ---- Profile ----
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

                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .background(Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                name.trim().firstOrNull()?.uppercase() ?: "?",
                                color = AccentPurple,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (name.isBlank()) "Your name" else name,
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (bank.isNotBlank() || last4.isNotBlank()) {
                                Text(
                                    listOf(
                                        bank,
                                        if (last4.isBlank()) "" else "ending $last4"
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 13.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))
                        EyeToggle()
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .clickable { showPhoneSheet = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Phone,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            if (phone.isBlank()) "Add phone number" else "+91 $phone",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (phone.isBlank()) "Add" else "Edit",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            HubHeading("Your weeks")

            // ---- Weekly summary ----
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LegendDot("Income", IncomeGreen)
                        Spacer(modifier = Modifier.width(16.dp))
                        LegendDot("Spent", AccentPurple)
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            "Tap a week",
                            color = AccentText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    WeeklyBars(weeks) { selectedWeek = it }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // ---- Last week ----
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { selectedWeek = 1 }
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Last week", color = TextWhiteSoft, fontSize = 13.sp)

                    if (lastWeekSpent <= 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "No spending recorded",
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        Text(
                            rupees(lastWeekSpent),
                            color = TextWhite,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        val (changeText, changeColor) = when {
                            change == null -> "Nothing to compare yet" to TextWhiteSoft
                            change > 0 -> "$change% more than the week before" to ExpenseRed
                            change < 0 -> "${-change}% less than the week before" to IncomeGreen
                            else -> "Same as the week before" to TextWhiteSoft
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(changeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                changeText,
                                color = changeColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (lastWeekTop != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CategoryIcon(lastWeekTop.first, 18)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Mostly ${lastWeekTop.first}, ${rupees(lastWeekTop.second)}",
                                    color = TextWhiteSoft,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            HubHeading("Your 5 biggest expenses")

            // ---- Top spends ----
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    if (topSpends.isEmpty()) {
                        Text(
                            "Your biggest expenses will show up here.",
                            color = TextWhiteSoft,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                        )
                    }

                    topSpends.forEach { t ->
                        val cat = categoryFor(t)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(t) }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .background(categoryTint(cat).copy(alpha = 0.18f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                CategoryIcon(cat, 22)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    t.title,
                                    color = TextWhite,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(cat, color = TextWhiteSoft, fontSize = 12.sp, maxLines = 1)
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
            }

            Spacer(modifier = Modifier.height(24.dp))

            HubHeading("Settings and help")

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                HubRow(
                    Icons.Rounded.Groups, ThemeState.palette.tints[1],
                    "Split with friends", "Describe a trip, see who owes whom"
                ) { showSplit = true }
                HubDivider()
                HubRow(
                    Icons.Rounded.CloudDone, ThemeState.palette.tints[0],
                    "Login and backup",
                    if (CloudBackup.loggedIn) "On · ${CloudBackup.email}"
                    else "Keep your data safe if you change your phone"
                ) { showBackup = true }
                HubDivider()
                HubRow(
                    Icons.Rounded.Settings, ThemeState.palette.tints[2],
                    "Preferences", "Theme, PIN, app lock and your data"
                ) { showPrefs = true }
                HubDivider()
                HubRow(
                    Icons.Rounded.Description, ThemeState.palette.tints[1],
                    "Export statement", "Download as PDF or CSV"
                ) { showExport = true }
                HubDivider()
                HubRow(
                    Icons.Rounded.Lightbulb, ThemeState.palette.tints[3],
                    "Help", if (showFaq) "Tap to close" else "Answers to common questions",
                    isOpen = showFaq
                ) { showFaq = !showFaq }

                AnimatedVisibility(visible = showFaq) {
                    Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) {
                        faqs.forEachIndexed { index, (question, answer) ->
                            val open = openFaq == index
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { openFaq = if (open) -1 else index }
                                    .animateContentSize()
                                    .padding(vertical = 11.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        question,
                                        color = TextWhite,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        if (open) Icons.Rounded.KeyboardArrowUp
                                        else Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = if (open) "Close" else "Open",
                                        tint = TextWhiteSoft,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (open) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        answer,
                                        color = TextWhiteSoft,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(140.dp))
        }
    }

    // ---- week details page (opens on top when a week is tapped) ----
    selectedWeek?.let { k ->
        WeekDetailScreen(
            weeksAgo = k,
            currentWeekStart = currentWeekStart,
            transactions = transactions,
            onBack = { selectedWeek = null },
            onOpen = onOpen
        )
    }

    // ---- sheets ----

    if (showPhoneSheet) {
        var draft by remember { mutableStateOf(phone) }

        HubSheet(
            title = "Phone number",
            subtitle = "Saved only on this phone",
            onDismiss = { showPhoneSheet = false }
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = {
                    if (it.length <= 10 && it.all { c -> c in '0'..'9' }) draft = it
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("10-digit mobile number") },
                prefix = { Text("+91 ", color = TextWhiteSoft) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite,
                    focusedBorderColor = AccentPurple,
                    unfocusedBorderColor = GlassBorder,
                    cursorColor = AccentPurple,
                    focusedLabelColor = AccentText,
                    unfocusedLabelColor = TextWhiteSoft
                )
            )
            Spacer(modifier = Modifier.height(18.dp))
            HubButton(
                text = if (draft.isEmpty() && phone.isNotEmpty()) "Remove number" else "Save number",
                enabled = draft.length == 10 || (draft.isEmpty() && phone.isNotEmpty())
            ) {
                phone = draft
                scope.launch { context.dataStore.edit { it[USER_PHONE_KEY] = draft } }
                showPhoneSheet = false
            }
        }
    }

    if (showPrefs) {
        PreferencesScreen(onBack = { showPrefs = false })
    }

    if (showSplit) {
        SplitScreen(onBack = { showSplit = false })
    }

    if (showBackup) {
        BackupScreen(onBack = { showBackup = false })
    }

    if (showExport) {
        HubSheet(
            title = "Export statement",
            subtitle = if (transactions.size == 1) "1 transaction"
            else "${transactions.size} transactions",
            onDismiss = { showExport = false }
        ) {
            HubButton(text = "Download PDF", enabled = transactions.isNotEmpty()) {
                showExport = false
                pdfLauncher.launch("spendwise_statement.pdf")
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    showExport = false
                    csvLauncher.launch("spendwise_statement.csv")
                },
                enabled = transactions.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Download CSV", color = TextWhite, fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                "CSV opens in Excel or Google Sheets and includes saved bank messages. The PDF leaves the messages out, so it is safer to share.",
                color = TextWhiteSoft,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

// ---------------- week details page ----------------

@Composable
private fun WeekDetailScreen(
    weeksAgo: Int,
    currentWeekStart: Long,
    transactions: List<ExpenseTransaction>,
    onBack: () -> Unit,
    onOpen: (ExpenseTransaction) -> Unit
) {
    BackHandler(onBack = onBack)

    val startCal = Calendar.getInstance()
    startCal.timeInMillis = currentWeekStart
    startCal.add(Calendar.DAY_OF_YEAR, -7 * weeksAgo)
    val endCal = startCal.clone() as Calendar
    endCal.add(Calendar.DAY_OF_YEAR, 6)

    val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
    val rangeText = "${fmt.format(startCal.time)} – ${fmt.format(endCal.time)}"
    val title = when (weeksAgo) {
        0 -> "This week"
        1 -> "Last week"
        else -> "$weeksAgo weeks ago"
    }

    val weekTx = transactions.filter { weekIndexOf(it, currentWeekStart) == weeksAgo }
    val expenses = weekTx.filter { !it.isIncome }
    val incomes = weekTx.filter { it.isIncome }
    val spent = expenses.sumOf { hubAmount(it.amount) }
    val income = incomes.sumOf { hubAmount(it.amount) }
    val net = income - spent

    val todayIndex = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7
    val daysCounted = if (weeksAgo == 0) todayIndex + 1 else 7
    val perDay = spent / daysCounted

    val prevSpent = transactions
        .filter { !it.isIncome && weekIndexOf(it, currentWeekStart) == weeksAgo + 1 }
        .sumOf { hubAmount(it.amount) }
    val change =
        if (prevSpent > 0) ((spent - prevSpent) / prevSpent * 100).toInt() else null

    val daily = DoubleArray(7)
    expenses.forEach { t ->
        val d = hubDate(t)
        if (d != null) {
            daily[(d.get(Calendar.DAY_OF_WEEK) + 5) % 7] += hubAmount(t.amount)
        }
    }
    val dayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val maxDay = daily.maxOrNull() ?: 0.0
    val bigIndex = if (maxDay > 0) daily.indices.maxByOrNull { daily[it] } else null

    val byCategory = expenses
        .groupBy { categoryFor(it) }
        .map { (n, items) -> n to items.sumOf { hubAmount(it.amount) } }
        .sortedByDescending { it.second }

    HubBackground {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            HubTitle(title, rangeText, onBack)

            Spacer(modifier = Modifier.height(18.dp))

            if (weekTx.isEmpty()) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            "No dated transactions in this week.",
                            color = TextWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Only transactions with a saved date show up here. You can add a date with Edit.",
                            color = TextWhiteSoft,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            } else {
                // Spent hero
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
                        Text(
                            if (weeksAgo == 0) "Spent so far this week" else "Spent in this week",
                            color = Color.White.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            rupees(spent),
                            color = Color.White,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            when {
                                change == null -> "No earlier week to compare"
                                change > 0 -> "↑ $change% more than the week before"
                                change < 0 -> "↓ ${-change}% less than the week before"
                                else -> "Same as the week before"
                            },
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubStat("Income", rupees(income), Modifier.weight(1f), IncomeGreen)
                    HubStat(
                        "Net",
                        if (net > 0) "+${rupees(net)}" else rupees(net),
                        Modifier.weight(1f),
                        if (net >= 0) IncomeGreen else ExpenseRed
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubStat("Average per day", rupees(perDay), Modifier.weight(1f))
                    HubStat("Transactions", "${weekTx.size}", Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Spending by day
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            "Spending by day",
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (bigIndex != null) {
                            Text(
                                "Biggest day: ${dayLabels[bigIndex]} · ${rupees(daily[bigIndex])}",
                                color = TextWhiteSoft,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        DayBars(dayLabels, daily, bigIndex)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Where it went
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            "Where it went",
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (byCategory.isEmpty()) {
                            Text("No expenses this week", color = TextWhiteSoft, fontSize = 13.sp)
                        }
                        byCategory.forEach { (cat, amount) ->
                            HubCategoryBar(cat, amount, spent)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    "Transactions",
                    color = TextWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                weekTx.reversed().forEach { t ->
                    TransactionItem(t.title, t.amount, t.category, t.isIncome) { onOpen(t) }
                }
            }

            Spacer(modifier = Modifier.height(140.dp))
        }
    }
}

// ---------------- small pieces ----------------

@Composable
private fun HubBackground(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        content = content
    )
}

@Composable
private fun HubTitle(title: String, subtitle: String, onBack: () -> Unit) {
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
            Text(title, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextWhiteSoft, fontSize = 13.sp)
        }
    }
}

@Composable
private fun HubHeading(text: String) {
    Text(text, color = TextWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(12.dp))
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(color, CircleShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, color = TextWhiteSoft, fontSize = 12.sp)
    }
}

@Composable
private fun HubDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 72.dp, end = 16.dp)
            .height(1.dp)
            .background(Overlay.copy(alpha = 0.08f))
    )
}

// isOpen: null shows an arrow to a new page, true or false shows an open/close arrow
@Composable
private fun HubRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    isOpen: Boolean? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(tint.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextWhiteSoft, fontSize = 12.sp)
        }
        Icon(
            when (isOpen) {
                null -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
                true -> Icons.Rounded.KeyboardArrowUp
                false -> Icons.Rounded.KeyboardArrowDown
            },
            contentDescription = null,
            tint = TextWhiteSoft,
            modifier = Modifier.size(22.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PanelColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
        ) {
            Text(title, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextWhiteSoft, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
private fun HubButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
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
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HubStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextWhite
) {
    GlassCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(label, color = TextWhiteSoft, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                value,
                color = valueColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WeeklyBars(weeks: List<WeekData>, onWeekClick: (Int) -> Unit) {
    val maxValue = weeks.maxOf { maxOf(it.spent, it.income) }.coerceAtLeast(1.0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        weeks.forEach { w ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onWeekClick(w.weeksAgo) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HubBar(w.income, maxValue, IncomeGreen)
                    HubBar(w.spent, maxValue, AccentPurple)
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(w.label, color = TextWhiteSoft, fontSize = 11.sp, maxLines = 1)

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun HubBar(value: Double, maxValue: Double, color: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom
    ) {
        if (value > 0) {
            Text(hubCompact(value), color = TextWhiteSoft, fontSize = 9.sp, maxLines = 1)
        }

        Spacer(modifier = Modifier.height(3.dp))

        Box(
            modifier = Modifier
                .width(16.dp)
                .height(maxOf(4f, (value / maxValue * 100).toFloat()).dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (value > 0) color else Overlay.copy(alpha = 0.12f)
                )
        )
    }
}

@Composable
private fun DayBars(labels: List<String>, values: DoubleArray, highlight: Int?) {
    val maxValue = (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        labels.forEachIndexed { i, label ->
            val v = values[i]

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                if (v > 0) {
                    Text(hubCompact(v), color = TextWhiteSoft, fontSize = 9.sp, maxLines = 1)
                }

                Spacer(modifier = Modifier.height(3.dp))

                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .height(maxOf(4f, (v / maxValue * 90).toFloat()).dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                v <= 0 -> Overlay.copy(alpha = 0.12f)
                                i == highlight -> BalanceEnd
                                else -> AccentPurple
                            }
                        )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(label, color = TextWhiteSoft, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun HubCategoryBar(name: String, amount: Double, total: Double) {
    val share = if (total > 0) (amount / total).toFloat().coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(name, color = TextWhite, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(rupees(amount), color = TextWhiteSoft, fontSize = 13.sp)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(Overlay.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(share)
                    .clip(RoundedCornerShape(50))
                    .background(categoryTint(name))
            )
        }
    }
}