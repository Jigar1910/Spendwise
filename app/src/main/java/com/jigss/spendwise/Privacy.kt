package com.jigss.spendwise

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

val PIN_HASH_KEY = stringPreferencesKey("pin_hash")
val PIN_SALT_KEY = stringPreferencesKey("pin_salt")

object PrivacyState {
    var hidden by mutableStateOf(false)
    var pinSet by mutableStateOf(false)
    var pinHash = ""
    var pinSalt = ""
    const val AUTO_HIDE_MS = 15_000L
}

// Counts wrong PIN tries. Saved on the phone, so closing the box or the app does not reset it.
object PinGuard {
    private const val TRIES = 5
    private const val LONGEST_WAIT = 15 * 60_000L

    private fun box(context: Context) =
        context.applicationContext.getSharedPreferences("pin_guard", Context.MODE_PRIVATE)

    private fun waitFor(wrong: Int): Long {
        // 30 seconds after 5 wrong tries, then 1 minute, 2 minutes, and so on
        val round = (wrong / TRIES - 1).coerceIn(0, 5)
        return (30_000L shl round).coerceAtMost(LONGEST_WAIT)
    }

    fun waitLeft(context: Context): Long =
        (box(context).getLong("until", 0L) - System.currentTimeMillis())
            .coerceIn(0L, LONGEST_WAIT)

    // Returns the message to show
    fun wrong(context: Context): String {
        val count = box(context).getInt("wrong", 0) + 1
        val edit = box(context).edit().putInt("wrong", count)
        val mustWait = count % TRIES == 0
        if (mustWait) edit.putLong("until", System.currentTimeMillis() + waitFor(count))
        edit.commit()
        if (mustWait) return waitMessage(waitFor(count))
        val left = TRIES - count % TRIES
        return if (left == 1) "Wrong PIN. 1 try left." else "Wrong PIN. $left tries left."
    }

    fun waitMessage(ms: Long): String {
        val secs = (ms + 999) / 1000
        return if (secs < 60) "Too many tries. Wait $secs seconds."
        else "Too many tries. Wait ${(secs + 59) / 60} min."
    }

    fun reset(context: Context) {
        box(context).edit().clear().apply()
    }
}

fun maskIf(text: String): String = if (PrivacyState.hidden) "₹ ••••" else text

fun loadPrivacy(p: Preferences) {
    PrivacyState.pinHash = p[PIN_HASH_KEY] ?: ""
    PrivacyState.pinSalt = p[PIN_SALT_KEY] ?: ""
    PrivacyState.pinSet = PrivacyState.pinHash.isNotBlank()
    PrivacyState.hidden = PrivacyState.pinSet
}

private fun hashPin(pin: String, salt: String): String {
    val chars = pin.toCharArray()
    val saltBytes = salt.toByteArray()
    for (algorithm in listOf("PBKDF2WithHmacSHA256", "PBKDF2WithHmacSHA1")) {
        try {
            val spec = PBEKeySpec(chars, saltBytes, 20000, 256)
            val bytes = SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
            return bytes.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            // try the next algorithm
        }
    }
    return ""
}

private fun newSalt(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}

fun checkPin(pin: String): Boolean =
    PrivacyState.pinSet && PrivacyState.pinHash.isNotEmpty() &&
            hashPin(pin, PrivacyState.pinSalt) == PrivacyState.pinHash

fun savePin(context: Context, scope: CoroutineScope, pin: String) {
    val salt = newSalt()
    val hash = hashPin(pin, salt)
    if (hash.isEmpty()) {
        Toast.makeText(context, "Could not save the PIN. Try again.", Toast.LENGTH_LONG).show()
        return
    }
    PrivacyState.pinSalt = salt
    PrivacyState.pinHash = hash
    PrivacyState.pinSet = true
    PinGuard.reset(context)
    scope.launch {
        context.dataStore.edit {
            it[PIN_HASH_KEY] = hash
            it[PIN_SALT_KEY] = salt
        }
    }
}

fun clearPin(context: Context, scope: CoroutineScope) {
    PrivacyState.pinSet = false
    PrivacyState.pinHash = ""
    PrivacyState.pinSalt = ""
    PrivacyState.hidden = false
    scope.launch {
        context.dataStore.edit {
            it.remove(PIN_HASH_KEY)
            it.remove(PIN_SALT_KEY)
        }
    }
}

private fun Modifier.pinPanel(): Modifier =
    this.fillMaxWidth()
        .clip(RoundedCornerShape(28.dp))
        .background(PanelColor)
        .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
        .padding(22.dp)

// ---------------- PIN pad ----------------

@Composable
fun PinPad(
    title: String,
    subtitle: String,
    pin: String,
    error: String,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            title,
            color = TextWhite,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(subtitle, color = TextWhiteSoft, fontSize = 13.sp, textAlign = TextAlign.Center)

        Spacer(modifier = Modifier.height(20.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(4) { i ->
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(
                            if (i < pin.length) AccentPurple else Overlay.copy(alpha = 0.2f),
                            CircleShape
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            if (error.isBlank()) " " else error,
            color = ExpenseRed,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(10.dp))

        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { ch -> PinKey(ch.toString()) { onDigit(ch) } }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(modifier = Modifier.size(64.dp))
            PinKey("0") { onDigit('0') }
            PinKey("⌫") { onBackspace() }
        }
    }
}

@Composable
private fun PinKey(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(Overlay.copy(alpha = 0.08f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}

// Create a PIN and confirm it
@Composable
fun PinCreate(onCreated: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val tap = rememberTap()

    LaunchedEffect(pin) {
        if (pin.length == 4) {
            if (first.isEmpty()) {
                first = pin
                pin = ""
                error = ""
            } else if (pin == first) {
                onCreated(pin)
            } else {
                error = "PINs did not match. Start again."
                first = ""
                pin = ""
            }
        }
    }

    PinPad(
        title = if (first.isEmpty()) "Create your PIN" else "Confirm your PIN",
        subtitle = if (first.isEmpty()) "Choose 4 digits" else "Enter the same 4 digits again",
        pin = pin,
        error = error,
        onDigit = {
            if (pin.length < 4) {
                tap()
                pin += it
            }
        },
        onBackspace = { if (pin.isNotEmpty()) pin = pin.dropLast(1) }
    )
}

@Composable
fun PinSetupDialog(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.pinPanel(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PinCreate(onCreated = onDone)
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextWhiteSoft) }
        }
    }
}

@Composable
fun PinEntryDialog(
    onSuccess: () -> Unit,
    onDismiss: () -> Unit,
    onForgot: (() -> Unit)? = null
) {
    var pin by remember { mutableStateOf("") }
    val context = LocalContext.current
    var error by remember {
        val left = PinGuard.waitLeft(context)
        mutableStateOf(if (left > 0) PinGuard.waitMessage(left) else "")
    }
    val tap = rememberTap()
    val strong = rememberTap(strong = true)

    LaunchedEffect(pin) {
        if (pin.length == 4) {
            val left = PinGuard.waitLeft(context)
            if (left > 0) {
                error = PinGuard.waitMessage(left)
                pin = ""
            } else if (checkPin(pin)) {
                PinGuard.reset(context)
                onSuccess()
            } else {
                strong()
                error = PinGuard.wrong(context)
                pin = ""
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.pinPanel(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PinPad(
                title = "Enter your PIN",
                subtitle = "Your amounts are hidden for privacy",
                pin = pin,
                error = error,
                onDigit = {
                    if (pin.length < 4) {
                        tap()
                        pin += it
                    }
                },
                onBackspace = { if (pin.isNotEmpty()) pin = pin.dropLast(1) }
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextWhiteSoft) }
                if (onForgot != null) {
                    TextButton(onClick = onForgot) { Text("Forgot PIN?", color = AccentText) }
                }
            }
        }
    }
}

// ---------------- eye icon, used only on the green cards ----------------

@Composable
fun EyeToggle() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showEntry by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }

    val resetLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            showEntry = false
            showSetup = true
        }
    }

    // hide again after a while
    LaunchedEffect(PrivacyState.hidden, PrivacyState.pinSet) {
        if (!PrivacyState.hidden && PrivacyState.pinSet) {
            delay(PrivacyState.AUTO_HIDE_MS)
            PrivacyState.hidden = true
        }
    }

    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .clickable {
                when {
                    !PrivacyState.pinSet -> showSetup = true
                    !PrivacyState.hidden -> PrivacyState.hidden = true
                    else -> showEntry = true
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (PrivacyState.hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = "Show or hide amounts",
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }

    if (showEntry) {
        PinEntryDialog(
            onSuccess = {
                PrivacyState.hidden = false
                showEntry = false
            },
            onDismiss = { showEntry = false },
            onForgot = {
                if (deviceHasScreenLock(context)) {
                    val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    val intent = km.createConfirmDeviceCredentialIntent(
                        "Reset your PIN",
                        "Confirm it's you to set a new PIN"
                    )
                    if (intent != null) resetLauncher.launch(intent)
                } else {
                    Toast.makeText(
                        context,
                        "No phone screen lock found. Set one first, or use Delete my data in Preferences.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    if (showSetup) {
        PinSetupDialog(
            onDone = { pin ->
                savePin(context, scope, pin)
                PrivacyState.hidden = false
                showSetup = false
            },
            onDismiss = { showSetup = false }
        )
    }
}

// ---------------- Preferences row ----------------

@Composable
fun PrivacyRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 0 closed, 1 enter current PIN, 2 manage, 3 create new
    var step by remember { mutableStateOf(0) }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { step = if (PrivacyState.pinSet) 1 else 3 }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(AccentPurple.copy(alpha = 0.18f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("🔢", fontSize = 20.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Privacy PIN",
                    color = TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (PrivacyState.pinSet) "Change or remove your PIN"
                    else "Hide amounts behind a 4-digit PIN",
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
            }

            Text("›", color = TextWhiteSoft, fontSize = 24.sp)
        }
    }

    when (step) {
        1 -> PinEntryDialog(
            onSuccess = { step = 2 },
            onDismiss = { step = 0 }
        )
        2 -> Dialog(onDismissRequest = { step = 0 }) {
            Column(modifier = Modifier.pinPanel()) {
                Text(
                    "Privacy PIN",
                    color = TextWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { step = 3 },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPurple,
                        contentColor = Color.White
                    )
                ) {
                    Text("Change PIN")
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        clearPin(context, scope)
                        step = 0
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Remove PIN", color = ExpenseRed)
                }

                Spacer(modifier = Modifier.height(6.dp))

                TextButton(onClick = { step = 0 }) {
                    Text("Cancel", color = TextWhiteSoft)
                }
            }
        }
        3 -> PinSetupDialog(
            onDone = { pin ->
                savePin(context, scope, pin)
                step = 0
            },
            onDismiss = { step = 0 }
        )
        else -> {}
    }
}

// ---------------- registration step ----------------

@Composable
fun PinStep(onNext: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Text("Step 3 of 4", color = TextWhiteSoft, fontSize = 13.sp)

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Set your\nprivacy PIN",
            color = TextWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 38.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "All your amounts stay hidden until you enter this 4-digit PIN, so nobody can peek over your shoulder.",
            color = TextWhiteSoft,
            fontSize = 15.sp
        )

        Spacer(modifier = Modifier.height(28.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            PinCreate(
                onCreated = { pin ->
                    savePin(context, scope, pin)
                    PrivacyState.hidden = true
                    onNext()
                }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        TextButton(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
            Text("Skip for now", color = TextWhiteSoft)
        }
    }
}