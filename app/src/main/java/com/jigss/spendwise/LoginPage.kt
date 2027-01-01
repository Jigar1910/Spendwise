package com.jigss.spendwise

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private fun Context.activityOrNull(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

// ---------------- login steps, used by both pages below ----------------

private class LoginFlow(private val context: Context, private val scope: CoroutineScope) {
    var busy by mutableStateOf("")
    var message by mutableStateOf("")
    var otherAccount by mutableStateOf(0) // how many transactions belong to another login

    fun logIn(onReady: () -> Unit) {
        val activity = context.activityOrNull() ?: return
        if (busy.isNotEmpty()) return
        message = ""
        busy = "Opening Google…"
        scope.launch {
            try {
                when (val r = CloudBackup.logIn(activity)) {
                    is LoginResult.Ok -> backUp(full = true, add = false, onReady = onReady)
                    is LoginResult.Cancelled -> message = "Login was cancelled."
                    is LoginResult.Failed -> message = r.message
                }
            } finally {
                busy = ""
            }
        }
    }

    fun backUpNow(add: Boolean = false, onReady: () -> Unit = {}) {
        if (busy.isNotEmpty()) return
        message = ""
        otherAccount = 0
        scope.launch {
            try {
                backUp(full = true, add = add, onReady = onReady)
            } finally {
                busy = ""
            }
        }
    }

    private suspend fun backUp(full: Boolean, add: Boolean, onReady: () -> Unit) {
        busy = "Checking your backup…"
        when (val r = CloudBackup.sync(context, full, add)) {
            is BackupResult.Done -> onReady()
            is BackupResult.OtherAccount -> otherAccount = r.count
            is BackupResult.NotLoggedIn -> message = "Log in first."
            is BackupResult.Failed -> message = r.message
        }
    }

    fun logOut() {
        if (busy.isNotEmpty()) return
        message = ""
        otherAccount = 0
        busy = "Logging out…"
        scope.launch {
            try {
                CloudBackup.logOut(context)
            } finally {
                busy = ""
            }
        }
    }
}

@Composable
private fun rememberLoginFlow(): LoginFlow {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember { LoginFlow(context, scope) }
}

// ---------------- login page in the sign-up steps ----------------

@Composable
fun LoginStep(onDone: () -> Unit, onSkip: () -> Unit) {
    val flow = rememberLoginFlow()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(36.dp))

        CloudPicture()

        Spacer(modifier = Modifier.height(28.dp))

        Text(
            "Keep your money\nrecord safe",
            color = TextWhite,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = 36.sp
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            "Log in once, and your transactions come back even if you lose or change your phone.",
            color = TextWhiteSoft,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )

        Spacer(modifier = Modifier.height(26.dp))

        PromiseCard()

        Spacer(modifier = Modifier.height(26.dp))

        if (CloudBackup.loggedIn) {
            // Logged in, but the first backup could not finish
            Text(
                "Logged in as ${CloudBackup.email}",
                color = AccentText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            BigButton("Try again", flow.busy) { flow.backUpNow(onReady = onDone) }
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(onClick = onDone, enabled = flow.busy.isEmpty()) {
                Text("Continue, back up later", color = TextWhiteSoft)
            }
        } else {
            GoogleButton(flow.busy) { flow.logIn(onReady = onDone) }
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(onClick = onSkip, enabled = flow.busy.isEmpty()) {
                Text("Skip for now", color = TextWhiteSoft)
            }
        }

        ProblemText(flow.message)
    }

    OtherAccountDialog(flow, onReady = onDone)
}

// ---------------- Login and backup page, opened from My Hub ----------------

@Composable
fun BackupScreen(onBack: () -> Unit) {
    val flow = rememberLoginFlow()
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(modifier = Modifier.height(20.dp))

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
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    "Login and backup",
                    color = TextWhite,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Your data, safe on every phone",
                    color = TextWhiteSoft,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (CloudBackup.loggedIn) AccountCard()
        else Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CloudPicture()
        }

        Spacer(modifier = Modifier.height(18.dp))

        PromiseCard()

        Spacer(modifier = Modifier.height(22.dp))

        if (CloudBackup.loggedIn) {
            BigButton("Back up now", flow.busy) { flow.backUpNow() }
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = { flow.logOut() },
                enabled = flow.busy.isEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Log out of Google", color = ExpenseRed)
            }
        } else {
            GoogleButton(flow.busy) { flow.logIn(onReady = {}) }
        }

        ProblemText(flow.message)

        Spacer(modifier = Modifier.height(140.dp))
    }

    OtherAccountDialog(flow, onReady = {})
}

// ---------------- small pieces ----------------

@Composable
private fun AccountCard() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                CloudBackup.name.ifBlank { CloudBackup.email }
                    .trim().firstOrNull()?.uppercase() ?: "?",
                color = AccentPurple,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                CloudBackup.name.ifBlank { "Logged in" },
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                CloudBackup.email,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                when {
                    CloudBackup.working -> "Backing up…"
                    CloudBackup.lastBackup == 0L -> "Not backed up yet"
                    else -> "Last backup: ${timeLabel(CloudBackup.lastBackup)}"
                },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun CloudPicture() {
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(168.dp)
                .background(AccentPurple.copy(alpha = 0.12f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(128.dp)
                .background(AccentPurple.copy(alpha = 0.22f), CircleShape)
        )
        Box(
            modifier = Modifier
                .size(88.dp)
                .background(Brush.linearGradient(listOf(BalanceStart, BalanceEnd)), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.CloudDone,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(42.dp)
            )
        }
    }
}

@Composable
private fun PromiseCard() {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            PromiseRow(
                Icons.Rounded.CloudDone,
                "What is backed up",
                "Name, amount, category, note and date of your transactions, and your budget"
            )
            PromiseRow(
                Icons.Rounded.Lock,
                "What is never uploaded",
                "Bank messages, account numbers and your bank balance"
            )
            PromiseRow(
                Icons.Rounded.PhoneAndroid,
                "What stays on this phone",
                "Photos, your PIN and payments waiting for Yes or No"
            )
            Text(
                "Other users cannot see your backup. The Spendwise team can access it only to run the service or to help you.",
                color = TextWhiteSoft,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun PromiseRow(icon: ImageVector, title: String, body: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(AccentPurple.copy(alpha = 0.18f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = AccentText,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = TextWhiteSoft, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun GoogleButton(busy: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = busy.isEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, GlassBorder),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White,
            contentColor = Color(0xFF1F2937),
            disabledContainerColor = Color.White.copy(alpha = 0.8f),
            disabledContentColor = Color(0xFF1F2937)
        )
    ) {
        if (busy.isEmpty()) {
            Icon(
                Icons.Rounded.AccountCircle,
                contentDescription = null,
                tint = AccentPurple,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text("Continue with Google", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        } else {
            BusyContent(busy, AccentPurple)
        }
    }
}

@Composable
private fun BigButton(text: String, busy: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = busy.isEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = AccentPurple,
            contentColor = Color.White,
            disabledContainerColor = AccentPurple.copy(alpha = 0.7f),
            disabledContentColor = Color.White
        )
    ) {
        if (busy.isEmpty()) Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else BusyContent(busy, Color.White)
    }
}

@Composable
private fun BusyContent(text: String, color: Color) {
    CircularProgressIndicator(
        color = color,
        strokeWidth = 2.dp,
        modifier = Modifier.size(20.dp)
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ProblemText(text: String) {
    if (text.isBlank()) return
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text,
        color = ExpenseRed,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

// This phone still has transactions of a different Google account
@Composable
private fun OtherAccountDialog(flow: LoginFlow, onReady: () -> Unit) {
    val count = flow.otherAccount
    if (count == 0) return

    Dialog(onDismissRequest = { flow.logOut() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .padding(22.dp)
        ) {
            Text(
                "This is a different account",
                color = TextWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                (if (count == 1) "1 transaction on this phone belongs"
                else "$count transactions on this phone belong") +
                        " to another Google account. Add them to ${CloudBackup.email} too?",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = { flow.backUpNow(add = true, onReady = onReady) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                )
            ) {
                Text("Yes, add them")
            }
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = { flow.logOut() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("No, use another account", color = TextWhiteSoft)
            }
        }
    }
}