package com.jigss.spendwise

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.util.Calendar

// ===================== EDIT THESE =====================
private const val FOUNDER_NAME = "Jigarjeet Kaur"
private const val FOUNDER_TITLE = "Founder and Developer"
private const val FOUNDER_STUDY = "B.Tech Cybersecurity, UPES Dehradun, 2025–2029"
private const val FOUNDER_BIO =
    "I'm a Cybersecurity student who enjoys turning everyday problems into simple, useful technology. " +
            "Spendwise is my first Android app. It brings together the two things I care about most: " +
            "software that is easy to use, and software that respects people's privacy."
private const val FOUNDER_WHY =
    "Small payments are easy to make and even easier to forget. I made Spendwise so that anyone can " +
            "see where their money goes, without typing every payment and without giving up their privacy."
private const val CONTACT_EMAIL = "kaurjigarjeet96@gmail.com"
private const val LINKEDIN_URL = "https://www.linkedin.com/in/jigarjeet-kaur-b89a88269"
private const val GITHUB_URL = "https://github.com/Jigar1910"
private const val POLICY_DATE = "27 December 2026"
// ======================================================

private fun say(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

private fun writeEmail(context: Context) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(CONTACT_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "Hello from Spendwise")
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        say(context, "No email app found")
    }
}

private fun openWeb(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        say(context, "Could not open the link")
    }
}

// ---------------- the texts ----------------

private val features = listOf(
    "Track" to listOf(
        "Find payments in your bank messages",
        "Answer Yes or No right in the notification",
        "Add expenses and income, paid online or in cash",
        "Keep count of the cash in your hand",
        "Get categories suggested, and remembered for next time"
    ),
    "Plan" to listOf(
        "Set a budget and see what you can spend today",
        "Get a warning before the budget runs out",
        "Save for goals and see how much you have saved so far"
    ),
    "Understand" to listOf(
        "Report card for every month, compared with the month before",
        "Charts, weekly summaries and money tips",
        "Night summary of your day, around 9 PM"
    ),
    "With friends" to listOf(
        "Split a trip: describe it in your own words and AI sorts who owes whom",
        "Udhaar: money you gave or took, with reminders to send"
    ),
    "Make it yours" to listOf(
        "Six colour themes, each in light and dark",
        "Home screen widget with today's spending",
        "Online backup with Google login",
        "Statement as PDF or CSV"
    )
)

private val protection = listOf(
    "Bank messages are read on your phone and never uploaded",
    "Balances, account numbers and reference numbers are hidden before a message is saved",
    "Payment messages from ordinary phone numbers are ignored as fake",
    "The privacy PIN is never stored as it is, only as a salted hash, and wrong tries are limited",
    "App lock uses your phone's own fingerprint, face or PIN",
    "Alerts show no amounts while the phone is locked",
    "The online backup can be opened only with your own login"
)

private val builtWith = listOf(
    "Language and design" to "Kotlin, Jetpack Compose, Material 3",
    "Data on the phone" to "Room, DataStore, Coroutines",
    "Login and backup" to "Firebase Authentication, Cloud Firestore",
    "AI Split" to "Gemini through Firebase AI Logic, protected by App Check"
)

private val privacyPolicy = listOf(
    "In short" to
            "Your money data stays on your phone. It goes online only if you log in for a backup or use AI Split. " +
            "There are no ads, no tracking for ads, and your data is never sold.",
    "What is saved on your phone" to
            "Your profile, transactions, notes, photos, budget, savings goals, cash, udhaar, splits and settings. " +
            "Other apps cannot open this data.",
    "Bank messages" to
            "If you allow it, Spendwise reads SMS on your phone to find payments. Messages that are not payments are not saved. " +
            "In payment messages, balances and long numbers are hidden before saving. Bank messages are never uploaded and never sent to AI. " +
            "You can take back this permission at any time in your phone's settings.",
    "Google login and backup" to
            "This is optional. When you log in, Google gives Spendwise your name and email address. The backup keeps the name, amount, category, " +
            "date and note of your transactions, whether they were paid in cash, and your budget. It is stored in Google Firebase. " +
            "Bank messages, photos, account numbers, your PIN, cash balance, udhaar and splits are not in the backup.",
    "AI Split" to
            "This is optional. The text you write, and the names of the people in the split, are sent to Google's Gemini to work out the split. " +
            "Google may use such text to improve its services, so do not write anything private there.",
    "Technical information" to
            "When login, backup or AI Split is used, Google may receive technical details such as your IP address and device type, " +
            "to run the service and keep it safe.",
    "Deleting your data" to
            "Preferences, then Delete my data, erases everything on the phone. If you are logged in, it also deletes your online backup and login.",
    "Questions" to
            "Write to $CONTACT_EMAIL."
)

private val termsOfUse = listOf(
    "About the app" to
            "Spendwise is a personal project made by a student. It helps you keep track of your own spending. " +
            "It is not a bank, does not move money, and is not connected to any bank.",
    "Not financial advice" to
            "Tips, limits and summaries are only for information. Please make money decisions on your own judgement.",
    "Check the amounts" to
            "Payment detection can miss a payment or read one wrongly, and AI Split can make mistakes. " +
            "Your bank statement is always the correct record.",
    "Your part" to
            "Use the app for your own records, keep your phone and PIN safe, and add details of other people only when it is okay with them.",
    "Your data" to
            "Your data belongs to you. The privacy policy explains what is saved and where. Make a backup, because data that is only on the phone " +
            "is lost if the phone is lost or the app is removed.",
    "No guarantee" to
            "The app is provided as it is. It may change or stop working, and it comes without a guarantee that it is free of mistakes.",
    "Questions" to
            "Write to $CONTACT_EMAIL."
)

// ---------------- Privacy policy and Terms of use ----------------

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) =
    LegalScreen("Privacy policy", privacyPolicy, onBack)

@Composable
fun TermsScreen(onBack: () -> Unit) =
    LegalScreen("Terms of use", termsOfUse, onBack)

@Composable
private fun LegalScreen(title: String, parts: List<Pair<String, String>>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    MoneyPage(title = title, onBack = onBack) {
        Text("Last updated: $POLICY_DATE", color = TextWhiteSoft, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(14.dp))
        parts.forEach { (heading, text) ->
            AboutCard(heading) { SoftLines(text) }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

// ---------------- About ----------------

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    var showPrivacy by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }

    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }
    val year = remember { Calendar.getInstance().get(Calendar.YEAR) }

    MoneyPage(title = "About", onBack = onBack) {
        // Name of the app
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(Color.White.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("₹", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text("Spendwise", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Your money, your control.", color = Color.White.copy(alpha = 0.88f), fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Version $version", color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(14.dp))

        AboutCard("What is Spendwise?") {
            SoftLines(
                "Spendwise is a smart money companion made for the way India pays today. Most of us make several small UPI payments " +
                        "a day and forget them by evening. Spendwise finds those payments in your bank messages, asks you one simple question, " +
                        "Yes or No, and does the rest."
            )
            Spacer(modifier = Modifier.height(10.dp))
            SoftLines(
                "It brings your whole money life into one place: online payments, cash in your hand, budgets, savings goals, udhaar with friends " +
                        "and even trip expenses, which AI can split from a few lines written in your own words. Every month you get a report card that shows " +
                        "where your money went and what changed since the month before."
            )
            Spacer(modifier = Modifier.height(10.dp))
            SoftLines(
                "Privacy was part of the design from the start. Your bank messages never leave your phone, private numbers are hidden " +
                        "before anything is saved, and an online backup is made only if you choose it."
            )
        }
        Spacer(modifier = Modifier.height(14.dp))

        AboutCard("What you can do") {
            features.forEachIndexed { index, (group, lines) ->
                if (index > 0) Spacer(modifier = Modifier.height(14.dp))
                Text(group, color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(4.dp))
                lines.forEach { TickLine(it) }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))

        AboutCard("How your data is protected") {
            protection.forEach { TickLine(it) }
        }
        Spacer(modifier = Modifier.height(14.dp))

        FounderCard(
            onEmail = { writeEmail(context) },
            onLink = { openWeb(context, it) }
        )
        Spacer(modifier = Modifier.height(14.dp))

        AboutCard("Built with") {
            builtWith.forEachIndexed { index, (part, tools) ->
                if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                Text(part, color = TextWhiteSoft, fontSize = 12.sp)
                Text(tools, color = TextWhite, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        Spacer(modifier = Modifier.height(14.dp))

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                LinkLine("Privacy policy") { showPrivacy = true }
                LinkLine("Terms of use") { showTerms = true }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        Text(
            "Made in India",
            color = TextWhiteSoft,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "© $year $FOUNDER_NAME. All rights reserved.",
            color = TextWhiteSoft,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(60.dp))
    }

    SlidePage(visible = showPrivacy) { PrivacyPolicyScreen(onBack = { showPrivacy = false }) }
    SlidePage(visible = showTerms) { TermsScreen(onBack = { showTerms = false }) }
}

@Composable
private fun FounderCard(onEmail: () -> Unit, onLink: (String) -> Unit) {
    val context = LocalContext.current
    // The photo is res/drawable/founder.jpg. Without it, the first letter is shown.
    val photo = remember {
        val id = context.resources.getIdentifier("founder", "drawable", context.packageName)
        if (id == 0) null else BitmapFactory.decodeResource(context.resources, id)?.asImageBitmap()
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Meet the founder", color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .size(128.dp)
                    .background(Brush.linearGradient(listOf(BalanceStart, BalanceEnd)), CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (photo != null) {
                    Image(
                        bitmap = photo,
                        contentDescription = "Photo of $FOUNDER_NAME",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        FOUNDER_NAME.take(1),
                        color = Color.White,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))

            Text(FOUNDER_NAME, color = TextWhite, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(FOUNDER_TITLE, color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(FOUNDER_STUDY, color = TextWhiteSoft, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(16.dp))

            SoftLines(FOUNDER_BIO)
            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(AccentPurple.copy(alpha = 0.14f))
                    .padding(16.dp)
            ) {
                Text("Why I made Spendwise", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(6.dp))
                Text(FOUNDER_WHY, color = TextWhite, fontSize = 14.sp, lineHeight = 21.sp)
            }
            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (CONTACT_EMAIL.isNotBlank()) FounderButton("Say hello", onEmail)
                if (LINKEDIN_URL.isNotBlank()) FounderButton("LinkedIn") { onLink(LINKEDIN_URL) }
                if (GITHUB_URL.isNotBlank()) FounderButton("GitHub") { onLink(GITHUB_URL) }
            }
        }
    }
}

// ---------------- small pieces ----------------

@Composable
private fun FounderButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 14.dp)
    ) {
        Text(text, color = TextWhite, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun AboutCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(title, color = TextWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SoftLines(text: String) {
    Text(
        text,
        color = TextWhiteSoft,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun TickLine(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text("✓", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.width(10.dp))
        Text(text, color = TextWhite, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LinkLine(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextWhite, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text("›", color = TextWhiteSoft, fontSize = 22.sp)
    }
}

