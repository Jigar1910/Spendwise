package com.jigss.spendwise

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.data.DetectedPayment
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PayAmber = Color(0xFFF59E0B)

// Used when Android does not show the permission question any more
private fun openAppSettings(context: Context) {
    try {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Could not open settings", Toast.LENGTH_SHORT).show()
    }
}

private fun openAlertSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Could not open settings", Toast.LENGTH_SHORT).show()
    }
}

private fun alertsAllowed(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

@Composable
fun PaymentsScreen(
    payments: List<DetectedPayment>,
    transactions: List<ExpenseTransaction>,
    categoryRules: Map<String, String>,
    names: Map<String, String>,
    onBack: () -> Unit,
    onYes: (payment: DetectedPayment, name: String, category: String) -> Unit,
    onCash: (DetectedPayment) -> Unit,
    onUdhaar: (DetectedPayment, String) -> Unit,
    onNo: (DetectedPayment) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var detectionOn by remember { mutableStateOf(isDetectionOn(context)) }
    var alertsOn by remember { mutableStateOf(alertsAllowed(context)) }
    var explain by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf(false) }
    var checkUp by remember { mutableStateOf(false) }

    // Notices the change when you come back from the phone's settings
    LaunchedEffect(Unit) {
        while (true) {
            detectionOn = isDetectionOn(context)
            alertsOn = alertsAllowed(context)
            delay(1000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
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
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    "Notifications",
                    color = TextWhite,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    when (payments.size) {
                        0 -> "You're all caught up"
                        1 -> "1 payment waiting for you"
                        else -> "${payments.size} payments waiting for you"
                    },
                    color = TextWhiteSoft,
                    fontSize = 13.sp
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                DetectionCard(
                    detectionOn = detectionOn,
                    alertsOn = alertsOn,
                    onTurnOn = {
                        if (!detectionOn) explain = true
                        else openAlertSettings(context)
                    }
                )
            }

            items(payments, key = { it.ref }) { p ->
                FoundPaymentCard(
                    p = p,
                    savedName = names[p.payee],
                    savedCategory = categoryRules[p.payee],
                    maybeAdded = transactions.any { t ->
                        val ms = txMillis(t)
                        t.isIncome == p.isIncome && ms != null &&
                                BudgetState.startOfDay(ms) == BudgetState.startOfDay(p.dateMillis) &&
                                amountToDouble(t.amount) == p.amountPaise / 100.0
                    },
                    onYes = { name, category -> onYes(p, name, category) },
                    onCash = { onCash(p) },
                    onUdhaar = { name -> onUdhaar(p, name) },
                    onNo = { onNo(p) }
                )
            }

            if (payments.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = IncomeGreen,
                            modifier = Modifier.size(46.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "No payments waiting",
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            if (detectionOn) "New payments will show up here by themselves."
                            else "Turn on detection above, or paste a bank message.",
                            color = TextWhiteSoft,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                        .clickable { paste = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = AccentText,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "Paste a bank message",
                        color = TextWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = { checkUp = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Payments not showing up? Check detection", color = AccentText, fontSize = 13.sp)
                }
            }
        }
    }

    if (explain) ExplainSheet(onDismiss = { explain = false })
    if (paste) PasteSheet(onDismiss = { paste = false })
    if (checkUp) CheckSheet(onDismiss = { checkUp = false })
}

// ---------------- on or off ----------------

@Composable
private fun DetectionCard(detectionOn: Boolean, alertsOn: Boolean, onTurnOn: () -> Unit) {
    if (detectionOn && alertsOn) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(IncomeGreen.copy(alpha = 0.12f))
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = IncomeGreen,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                "Payment detection is on",
                color = TextWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
            .padding(20.dp)
    ) {
        Icon(
            Icons.Rounded.Notifications,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            if (detectionOn) "Allow alerts" else "Find my payments automatically",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            if (detectionOn) "Detection is on. Allow alerts so Spendwise can tell you when it finds a payment."
            else "Spendwise can spot payments in your bank messages and ask you before adding them.",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onTurnOn,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = AccentPurple
            )
        ) {
            Text(if (detectionOn) "Allow alerts" else "Turn on", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ExplainSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }

    val ask = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (isDetectionOn(context)) {
            SmsReader.catchUp(context)
            onDismiss()
        } else {
            refused = true
        }
    }

    PaySheet(
        title = "Before you turn it on",
        subtitle = "What Spendwise reads, and what it does not",
        onDismiss = onDismiss
    ) {
        ExplainLine("It reads your SMS to find payment messages from your bank, also when the app is closed.")
        ExplainLine("Every other message is ignored and never saved.")
        ExplainLine("What it finds stays on this phone. Spendwise does not send your messages to anyone.")
        ExplainLine("Nothing is added until you tap Yes. You can turn this off at any time in Settings.")

        if (refused) {
            Spacer(modifier = Modifier.height(10.dp))
            PayNote(
                "SMS permission was not given. Open settings, tap Permissions, then SMS, and choose Allow.",
                PayAmber
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        PayButton(if (refused) "Open settings" else "Continue", enabled = true) {
            if (refused) {
                onDismiss()
                openAppSettings(context)
            } else {
                val wanted = SMS_PERMISSIONS.toMutableList()
                if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
                ask.launch(wanted.toTypedArray())
            }
        }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Not now", color = TextWhiteSoft)
        }
    }
}

@Composable
private fun ExplainLine(text: String) {
    Row(modifier = Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = IncomeGreen,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text,
            color = TextWhite,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

// ---------------- why is nothing coming? ----------------

@Composable
private fun CheckSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var smsOn by remember { mutableStateOf(isDetectionOn(context)) }
    var alertsOn by remember { mutableStateOf(alertsAllowed(context)) }
    var last by remember { mutableStateOf(DetectionLog.read(context)) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            smsOn = isDetectionOn(context)
            alertsOn = alertsAllowed(context)
            last = DetectionLog.read(context)
            delay(1000)
        }
    }

    PaySheet(
        title = "Check detection",
        subtitle = "Both should be green",
        onDismiss = onDismiss
    ) {
        CheckLine(smsOn, "Spendwise can read bank messages", "SMS permission is off")
        CheckLine(alertsOn, "Spendwise can send alerts", "Alerts are blocked")

        Spacer(modifier = Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Overlay.copy(alpha = 0.06f))
                .padding(14.dp)
        ) {
            Text("Last bank message seen", color = TextWhiteSoft, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                if (last.first == 0L) "None yet" else last.second,
                color = TextWhite,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            if (last.first > 0L) {
                Text(timeLabel(last.first), color = TextWhiteSoft, fontSize = 12.sp)
            }
        }

        if (note.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(note, color = TextWhite, fontSize = 14.sp, lineHeight = 20.sp)
        }

        Spacer(modifier = Modifier.height(16.dp))

        when {
            !smsOn -> PayButton("Open settings", enabled = true) { openAppSettings(context) }
            !alertsOn -> PayButton("Allow alerts", enabled = true) { openAlertSettings(context) }
            else -> {
                PayButton("Check today's messages now", enabled = true) {
                    scope.launch {
                        note = when (val found = SmsReader.checkLastDay(context)) {
                            null -> "Could not read your messages."
                            0 -> "No new payments in the last 24 hours."
                            1 -> "Found 1 new payment. Close this to see it."
                            else -> "Found $found new payments. Close this to see them."
                        }
                    }
                }
                TextButton(
                    onClick = {
                        PaymentAlerts.show(
                            context, "test", "Test alert", "Alerts from Spendwise are working."
                        )
                        note = "A test alert was sent. If you cannot see it, check Do Not Disturb and Spendwise's notification settings."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Send a test alert", color = AccentText)
                }
            }
        }
    }
}

@Composable
private fun CheckLine(ok: Boolean, good: String, bad: String) {
    Row(
        modifier = Modifier.padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = if (ok) "Working" else "Problem",
            tint = if (ok) IncomeGreen else ExpenseRed,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            if (ok) good else bad,
            color = TextWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

// ---------------- one found payment ----------------

@Composable
private fun FoundPaymentCard(
    p: DetectedPayment,
    savedName: String?,
    savedCategory: String?,
    maybeAdded: Boolean,
    onYes: (name: String, category: String) -> Unit,
    onCash: () -> Unit,
    onUdhaar: (name: String) -> Unit,
    onNo: () -> Unit
) {
    val tone = if (p.isIncome) IncomeGreen else ExpenseRed
    var name by remember(p.ref) {
        mutableStateOf(savedName ?: PaymentParser.niceName(p.payee))
    }
    var showMessage by remember(p.ref) { mutableStateOf(false) }
    // Money from an ATM goes to your cash, not to your spends
    val fromAtm = remember(p.ref) { isCashWithdrawal(p.message, p.isIncome) }
    var toCash by remember(p.ref) { mutableStateOf(fromAtm) }
    // null means it was not picked by hand
    var picked by remember(p.ref) { mutableStateOf<String?>(null) }

    val guessed = savedCategory
        ?: categoryOf(name.ifBlank { p.payee }).takeIf { it != "Others" }
    val category = picked ?: guessed

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(tone.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (p.isIncome) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = tone,
                        modifier = Modifier.size(23.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        maskIf(amountLabel(p.amountPaise / 100.0)),
                        color = TextWhite,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        when {
                            fromAtm -> "Cash withdrawn"
                            p.isIncome && p.payee.isBlank() -> "Received"
                            p.isIncome -> "Received from ${p.payee}"
                            p.payee.isBlank() -> "Paid"
                            else -> "Paid to ${p.payee}"
                        } +
                                " · ${timeLabel(p.dateMillis)}",
                        color = TextWhiteSoft,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            Text(
                if (showMessage) "Hide bank message" else "See bank message",
                color = AccentText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showMessage = !showMessage }
                    .padding(vertical = 4.dp)
            )
            if (showMessage) {
                Text(
                    if (PrivacyState.hidden) "Hidden for privacy. Show amounts to read it."
                    else p.message,
                    color = TextWhiteSoft,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            if (!p.trusted) {
                Spacer(modifier = Modifier.height(12.dp))
                PayNote(
                    "This came from \"${p.sender}\", not from the bank's usual sender. It could be fake. Check your bank app first.",
                    ExpenseRed
                )
            }
            if (maybeAdded) {
                Spacer(modifier = Modifier.height(12.dp))
                PayNote(
                    "You already have the same amount on this day. If it is the same payment, tap No.",
                    PayAmber
                )
            }

            if (fromAtm) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    if (toCash) "This goes to your cash. It is not counted as spending."
                    else "This is counted as spending.",
                    color = TextWhite,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Text(
                    if (toCash) "It was not cash" else "It was cash from an ATM",
                    color = AccentText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { toCash = !toCash }
                        .padding(vertical = 6.dp)
                )
            }

            if (!toCash) {
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (p.isIncome) "Who sent it? (optional)" else "What was it for? (optional)") },
                    placeholder = { Text(if (p.isIncome) "For example: Papa, Salary" else "For example: Chai, Canteen") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = payFieldColors()
                )

                if (!p.isIncome) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        when {
                            picked != null -> "Category"
                            savedCategory != null -> "Category, from your earlier choice"
                            guessed != null -> "Category, picked from the name"
                            else -> "Pick a category, or leave it as Unknown"
                        },
                        color = TextWhiteSoft,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // The chosen one comes first, so it is always visible
                        val ordered = PAYMENT_CATEGORIES.sortedByDescending { it == guessed }
                        ordered.forEach { c ->
                            PayChip(cat = c, selected = category == c) { picked = c }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onNo,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ExpenseRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ExpenseRed)
                ) {
                    Text("No, delete", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { if (toCash) onCash() else onYes(name.trim(), category ?: "") },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPurple,
                        contentColor = Color.White
                    )
                ) {
                    Text(if (toCash) "Add to cash" else "Yes, add", fontWeight = FontWeight.SemiBold)
                }
            }

            if (!toCash) {
                TextButton(
                    onClick = { onUdhaar(name.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("This is udhaar", color = AccentText, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun PayNote(text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            Icons.Rounded.Warning,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text,
            color = TextWhite,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PayChip(cat: String, selected: Boolean, onClick: () -> Unit) {
    val tint = categoryTint(cat)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = if (selected) 0.28f else 0.08f))
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) tint else GlassBorder,
                RoundedCornerShape(50)
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryIcon(cat, 16)
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            cat,
            color = TextWhite,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

// ---------------- add from a pasted message ----------------

@Composable
private fun PasteSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    PaySheet(
        title = "Paste a bank message",
        subtitle = "Useful if a payment was missed",
        onDismiss = onDismiss
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                text = it
                error = ""
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp),
            placeholder = { Text("Copy the SMS and paste it here") },
            shape = RoundedCornerShape(16.dp),
            colors = payFieldColors()
        )
        if (error.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(error, color = ExpenseRed, fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.height(16.dp))
        PayButton("Find payment", enabled = text.isNotBlank()) {
            val found = PaymentParser.parse(text)
            if (found == null) {
                error = "No payment found in this message. Paste the full SMS. If it still fails, add the payment with the + button."
            } else {
                scope.launch {
                    val isNew = PaymentStore.add(
                        context = context,
                        p = found,
                        message = text,
                        sender = "Pasted by you",
                        trusted = true,
                        dateMillis = found.messageTime ?: System.currentTimeMillis()
                    )
                    if (isNew) onDismiss()
                    else error = "This payment is already in your list, or you said Yes or No to it before."
                }
            }
        }
    }
}

// ---------------- small pieces ----------------

@Composable
private fun payFieldColors() = OutlinedTextFieldDefaults.colors(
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
private fun PaySheet(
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Text(title, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextWhiteSoft, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun PayButton(text: String, enabled: Boolean, onClick: () -> Unit) {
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