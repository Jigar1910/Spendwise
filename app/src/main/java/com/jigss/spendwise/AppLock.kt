package com.jigss.spendwise

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.launch

val APP_LOCK_KEY = booleanPreferencesKey("app_lock")

object AppLockState {
    var enabled by mutableStateOf(false)
    var locked by mutableStateOf(false)
}

fun deviceHasScreenLock(context: Context): Boolean {
    val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    return km.isDeviceSecure
}

private fun openSecuritySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (e: Exception) {
        Toast.makeText(context, "Could not open settings", Toast.LENGTH_SHORT).show()
    }
}

// ---------------- lock screen ----------------

@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) onUnlocked()
    }

    fun ask() {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val intent = km.createConfirmDeviceCredentialIntent(
            "Unlock Spendwise",
            "Use your phone lock to continue"
        )
        if (intent != null) {
            launcher.launch(intent)
        } else {
            // the phone no longer has a screen lock, so there is nothing to ask
            onUnlocked()
        }
    }

    LaunchedEffect(Unit) { ask() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(BalanceStart, BalanceEnd)
                        ),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("🔒", fontSize = 40.sp)
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                "Spendwise is locked",
                color = TextWhite,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "Unlock with your phone's fingerprint, face, PIN or pattern.",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            Button(
                onClick = { ask() },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                )
            ) {
                Text(
                    "Unlock",
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )
            }
        }
    }
}

// ---------------- Preferences row ----------------

@Composable
fun AppLockRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun setLock(on: Boolean) {
        AppLockState.enabled = on
        AppLockState.locked = false
        scope.launch {
            context.dataStore.edit { it[APP_LOCK_KEY] = on }
        }
    }

    // Turning the lock off also needs the phone lock. Otherwise anyone holding
    // the open app could remove the protection.
    val askBeforeOff = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) setLock(false)
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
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
                Text("🔐", fontSize = 20.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "App lock",
                    color = TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Ask for your phone lock when you open the app",
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
            }

            Switch(
                checked = AppLockState.enabled,
                onCheckedChange = { on ->
                    if (on && !deviceHasScreenLock(context)) {
                        Toast.makeText(
                            context,
                            "Set a screen lock on your phone first",
                            Toast.LENGTH_LONG
                        ).show()
                    } else if (on) {
                        setLock(true)
                    } else {
                        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                        val intent = km.createConfirmDeviceCredentialIntent(
                            "Turn off app lock",
                            "Use your phone lock to confirm"
                        )
                        // No phone lock any more, so there is nothing to ask
                        if (intent != null) askBeforeOff.launch(intent) else setLock(false)
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = AccentPurple,
                    checkedThumbColor = Color.White
                )
            )
        }
    }
}

// ---------------- registration step ----------------

@Composable
fun AppLockStep(onNext: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var warn by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Text("Step 2 of 4", color = TextWhiteSoft, fontSize = 13.sp)

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Protect your\nmoney",
            color = TextWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 38.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "App lock is optional. You can change it any time in Preferences.",
            color = TextWhiteSoft,
            fontSize = 15.sp
        )

        Spacer(modifier = Modifier.height(24.dp))

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Lock Spendwise",
                        color = TextWhite,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Ask for my phone lock when I open the app",
                        color = TextWhiteSoft,
                        fontSize = 12.sp
                    )
                }

                Switch(
                    checked = AppLockState.enabled,
                    onCheckedChange = { on ->
                        if (on && !deviceHasScreenLock(context)) {
                            warn = true
                        } else {
                            warn = false
                            AppLockState.enabled = on
                            AppLockState.locked = false
                            scope.launch {
                                context.dataStore.edit { it[APP_LOCK_KEY] = on }
                            }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = AccentPurple,
                        checkedThumbColor = Color.White
                    )
                )
            }
        }

        if (warn) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                "Your phone has no screen lock yet. Set one first, then come back and turn this on.",
                color = ExpenseRed,
                fontSize = 13.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    "How app lock works",
                    color = TextWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(10.dp))

                HowLine(
                    "1",
                    "Spendwise uses the same lock you use to open your phone: fingerprint, face, PIN or pattern."
                )
                HowLine(
                    "2",
                    "No screen lock on your phone yet? Open phone Settings, go to Security, and set a screen lock first."
                )
                HowLine(
                    "3",
                    "Then turn on the switch above. If you stay away from the app for more than 30 seconds, it will ask for your lock."
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = { openSecuritySettings(context) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Open phone security settings", color = TextWhite)
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentPurple,
                contentColor = Color.White
            )
        ) {
            Text("Continue", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HowLine(number: String, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(AccentPurple.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = AccentText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text,
            color = TextWhiteSoft,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f)
        )
    }
}