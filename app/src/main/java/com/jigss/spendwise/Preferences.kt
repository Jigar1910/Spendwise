package com.jigss.spendwise

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

val THEME_KEY = stringPreferencesKey("theme_mode")
val PALETTE_KEY = stringPreferencesKey("theme_colour")

// A second copy that can be read at once, before the first screen is shown
fun savePalette(context: Context, key: String) {
    context.getSharedPreferences("look", Context.MODE_PRIVATE).edit().putString("colour", key).apply()
}

fun savedPalette(context: Context): String? =
    context.getSharedPreferences("look", Context.MODE_PRIVATE).getString("colour", null)

// ---------------- helpers ----------------

private fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        toast(context, "Could not open settings")
    }
}

// ---------------- Preferences screen ----------------

@Composable
fun PreferencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showAbout by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var confirmGoogle by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var profileName by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        profileName = context.dataStore.data.first()[USER_NAME_KEY].orEmpty()
        CloudBackup.refresh(context)
    }

    BackHandler(onBack = onBack)

    PrefBackground {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(GlassFill)
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("←", color = TextWhite, fontSize = 20.sp)
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        "Preferences",
                        color = TextWhite,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text("Make Spendwise yours", color = TextWhiteSoft, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // ---- Appearance ----
            PrefSection("Appearance")

            ThemePicker(
                current = ThemeState.mode,
                onPick = { value ->
                    ThemeState.mode = value
                    scope.launch {
                        context.dataStore.edit { it[THEME_KEY] = value }
                    }
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "System (default) follows your phone's light or dark setting.",
                color = TextWhiteSoft,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(18.dp))

            ColourPicker(
                onPick = { key ->
                    ThemeState.usePalette(key)
                    savePalette(context, key)
                    SpendWidget.refresh(context)
                    scope.launch {
                        context.dataStore.edit { it[PALETTE_KEY] = key }
                    }
                }
            )

            Spacer(modifier = Modifier.height(24.dp))

            // ---- Privacy and notifications ----
            PrefSection("Privacy and notifications")

            AppLockRow()
            Spacer(modifier = Modifier.height(10.dp))
            PrivacyRow()
            Spacer(modifier = Modifier.height(10.dp))

            NightSummaryRow()
            Spacer(modifier = Modifier.height(10.dp))

            PrefRow("🔔", "Notification settings", "Manage Spendwise alerts") {
                openNotificationSettings(context)
            }
            Spacer(modifier = Modifier.height(10.dp))
            PrefRow("🔒", "Privacy policy", "How your data is handled") {
                showPrivacy = true
            }
            Spacer(modifier = Modifier.height(10.dp))
            PrefRow("📄", "Terms of use", "The rules for using the app") {
                showTerms = true
            }

            Spacer(modifier = Modifier.height(24.dp))

            // ---- Account ----
            PrefSection("Account")

            AccountSummary(profileName)
            Spacer(modifier = Modifier.height(10.dp))

            if (CloudBackup.loggedIn) {
                PrefRow("☁️", "Log out of Google", "Stops the backup. Everything stays on this phone") {
                    confirmGoogle = true
                }
            } else {
                PrefRow("☁️", "Log in with Google", "Keep your data safe if you change your phone") {
                    showBackup = true
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            PrefRow(
                "👤",
                "Remove my profile",
                "Removes your name, phone number and bank details",
                danger = true
            ) { confirmLogout = true }
            Spacer(modifier = Modifier.height(10.dp))
            PrefRow(
                "🗑️",
                "Delete my data",
                if (CloudBackup.loggedIn) "Erase everything, also the online backup"
                else "Erase everything stored on this phone",
                danger = true
            ) { confirmDelete = true }

            Spacer(modifier = Modifier.height(24.dp))

            // ---- About (last) ----
            PrefSection("About")

            PrefRow("ℹ️", "About Spendwise", "Our story, the founder and app info") {
                showAbout = true
            }

            Spacer(modifier = Modifier.height(110.dp))
        }
    }

    SlidePage(visible = showAbout) { AboutScreen(onBack = { showAbout = false }) }
    SlidePage(visible = showPrivacy) { PrivacyPolicyScreen(onBack = { showPrivacy = false }) }
    SlidePage(visible = showTerms) { TermsScreen(onBack = { showTerms = false }) }
    SlidePage(visible = showBackup) { BackupScreen(onBack = { showBackup = false }) }

    if (confirmGoogle) {
        ConfirmDialog(
            title = "Log out of Google?",
            message = "New changes will not be backed up until you log in again. " +
                    "Your transactions stay on this phone, and the backup you already have stays online.",
            confirmLabel = "Log out",
            onDismiss = { confirmGoogle = false },
            onConfirm = {
                confirmGoogle = false
                scope.launch { CloudBackup.logOut(context) }
            }
        )
    }

    if (confirmLogout) {
        ConfirmDialog(
            title = "Remove your profile?",
            message = "Your name, phone number and bank details will be removed from this phone, and you will see the sign-up pages again. " +
                    "Your transactions stay on this phone.",
            confirmLabel = "Remove",
            onDismiss = { confirmLogout = false },
            onConfirm = {
                confirmLogout = false
                scope.launch {
                    context.dataStore.edit { p ->
                        p.remove(USER_NAME_KEY)
                        p.remove(USER_EMAIL_KEY)
                        p.remove(USER_PHONE_KEY)
                        p.remove(USER_BANK_KEY)
                        p.remove(USER_LAST4_KEY)
                        p[ONBOARDED_KEY] = false
                    }
                    context.findActivity()?.recreate()
                }
            }
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete all data?",
            message = "This erases every transaction, photo, budget, your profile and settings on this phone. " +
                    when {
                        CloudBackup.loggedIn -> "Your online backup and login are deleted too. "
                        CloudBackup.hasBackupElsewhere(context) ->
                            "Your online backup stays. To delete it too, first log in from My Hub. "
                        else -> ""
                    } + "It cannot be undone.",
            confirmLabel = "Delete everything",
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    // The online copy goes first. If that fails, nothing on the phone is touched.
                    val activity = context.findActivity()
                    if (CloudBackup.loggedIn && activity != null) {
                        toast(context, "Deleting your data…")
                        val problem = CloudBackup.deleteOnline(activity)
                        if (problem != null) {
                            Toast.makeText(context, problem, Toast.LENGTH_LONG).show()
                            return@launch
                        }
                    }
                    TransactionStore.clear(context)
                    cleanUpPhotos(context, emptySet())
                    context.dataStore.edit { it.clear() }
                    context.findActivity()?.recreate()
                }
            }
        )
    }
}

// ---------------- who is logged in ----------------

@Composable
private fun AccountSummary(profileName: String) {
    val name = profileName.ifBlank { CloudBackup.name }.ifBlank { "Your account" }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(
                        Brush.linearGradient(listOf(BalanceStart, BalanceEnd)),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    name.take(1).uppercase(),
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(name, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (CloudBackup.loggedIn) CloudBackup.email else "Not logged in to Google",
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
                if (CloudBackup.loggedIn) {
                    Text(
                        if (CloudBackup.lastBackup > 0) "Last backup: ${timeLabel(CloudBackup.lastBackup)}"
                        else "No backup yet",
                        color = AccentText,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

// ---------------- theme picker ----------------

@Composable
private fun ThemePicker(current: String, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThemeOption("Light", Icons.Rounded.LightMode, "light", current, Modifier.weight(1f), onPick)
        ThemeOption("Dark", Icons.Rounded.DarkMode, "dark", current, Modifier.weight(1f), onPick)
        ThemeOption("System", Icons.Rounded.BrightnessAuto, "system", current, Modifier.weight(1f), onPick)
    }
}

// Six colours, three in a row
@Composable
private fun ColourPicker(onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PALETTES.chunked(3).forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                line.forEach { p ->
                    val selected = ThemeState.palette.key == p.key
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(GlassFill)
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) p.accent else GlassBorder,
                                RoundedCornerShape(20.dp)
                            )
                            .clickable { onPick(p.key) }
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(listOf(p.lightStart, p.lightEnd))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Text("✓", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            p.label,
                            color = TextWhite,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeOption(
    label: String,
    icon: ImageVector,
    value: String,
    current: String,
    modifier: Modifier,
    onPick: (String) -> Unit
) {
    val selected = current == value

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(GlassFill)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) AccentPurple else GlassBorder,
                RoundedCornerShape(20.dp)
            )
            .clickable { onPick(value) }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ThemePreview(value)

        Spacer(modifier = Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) AccentText else TextWhiteSoft,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                label,
                color = TextWhite,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            if (selected) "Selected" else "",
            color = AccentText,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun ThemePreview(value: String) {
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.78f)
            .clip(shape)
            .border(1.dp, Color(0x59808080), shape)
    ) {
        when (value) {
            "light" -> MiniScreen(light = true, modifier = Modifier.fillMaxSize())
            "dark" -> MiniScreen(light = false, modifier = Modifier.fillMaxSize())
            else -> Row(modifier = Modifier.fillMaxSize()) {
                MiniScreen(light = true, modifier = Modifier.weight(1f).fillMaxHeight())
                MiniScreen(light = false, modifier = Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun MiniScreen(light: Boolean, modifier: Modifier = Modifier) {
    val bg = if (light) Color(0xFFF1F5F9) else Color(0xFF071A17)
    val card = if (light) Color(0xFFFFFFFF) else Color(0xFF17302B)
    val line = if (light) Color(0x400F172A) else Color(0x4DFFFFFF)

    Column(
        modifier = modifier
            .background(bg)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(line)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(ThemeState.palette.lightStart, ThemeState.palette.lightEnd)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(card)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(card)
        )
    }
}

// ---------------- small pieces ----------------

@Composable
private fun PrefBackground(content: @Composable ColumnScope.() -> Unit) {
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
private fun PrefSection(title: String) {
    Text(
        title,
        color = TextWhite,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(modifier = Modifier.height(12.dp))
}

@Composable
private fun PrefRow(
    emoji: String,
    title: String,
    subtitle: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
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
                    .background(
                        (if (danger) ExpenseRed else AccentPurple).copy(alpha = 0.18f),
                        RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(emoji, fontSize = 20.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = if (danger) ExpenseRed else TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(subtitle, color = TextWhiteSoft, fontSize = 12.sp)
            }

            Text("›", color = TextWhiteSoft, fontSize = 24.sp)
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .padding(22.dp)
        ) {
            Text(
                title,
                color = TextWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(message, color = TextWhiteSoft, fontSize = 14.sp, lineHeight = 20.sp)

            Spacer(modifier = Modifier.height(20.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Cancel", color = TextWhite)
                }

                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = Color.White
                    )
                ) {
                    Text(confirmLabel)
                }
            }
        }
    }
}