package com.jigss.spendwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.launch

data class IntroPage(
    val emoji: String,
    val title: String,
    val body: String
)

private val introPages = listOf(
    IntroPage(
        "💰",
        "Your money,\nyour control",
        "See where every rupee goes, all in one clean place."
    ),
    IntroPage(
        "📲",
        "Payments that\ntrack themselves",
        "Spendwise reads your bank alerts and adds them for you. You just tap Yes or No."
    ),
    IntroPage(
        "🎯",
        "Small savings,\nbig goals",
        "Set a budget, follow your progress, and stay on track every month."
    )
)

@Composable
fun OnboardingFlow(onFinish: (String, String, String, String) -> Unit) {
    var stage by remember { mutableStateOf(0) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }

    BackHandler(enabled = stage > 0) {
        // Skip the login page when you are already logged in
        stage = if (stage == 2 && CloudBackup.loggedIn) 0 else stage - 1
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        when (stage) {
            0 -> IntroPages(onDone = {
                if (CloudBackup.loggedIn) {
                    if (name.isBlank()) name = CloudBackup.name
                    if (email.isBlank()) email = CloudBackup.email
                    stage = 2
                } else {
                    stage = 1
                }
            })
            1 -> LoginStep(
                onDone = {
                    if (name.isBlank()) name = CloudBackup.name
                    if (email.isBlank()) email = CloudBackup.email
                    stage = 2
                },
                onSkip = { stage = 2 }
            )
            2 -> ProfileStep(
                name = name,
                email = email,
                onName = { name = it },
                onEmail = { email = it },
                onNext = { stage = 3 }
            )

            3 -> AppLockStep(onNext = { stage = 4 })
            4 -> PinStep(onNext = { stage = 5 })
            else -> BankStep(
                onFinish = { bank, last4 ->
                    onFinish(name.trim(), email.trim(), bank, last4)
                }
            )
        }
    }
}

@Composable
fun IntroPages(onDone: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { introPages.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == introPages.size - 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                "Skip",
                color = TextWhiteSoft,
                fontSize = 15.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onDone() }
                    .padding(8.dp)
            )
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { index ->
            IntroPageContent(introPages[index])
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            repeat(introPages.size) { i ->
                val active = i == pagerState.currentPage
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .height(8.dp)
                        .width(if (active) 24.dp else 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) AccentPurple else Overlay.copy(alpha = 0.3f)
                        )
                )
            }
        }

        Button(
            onClick = {
                if (isLast) {
                    onDone()
                } else {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentPurple,
                contentColor = Color.White
            )
        ) {
            Text(
                if (isLast) "Get started" else "Next",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun IntroPageContent(page: IntroPage) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .background(AccentPurple.copy(alpha = 0.12f), CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(180.dp)
                    .background(AccentPurple.copy(alpha = 0.22f), CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .background(
                        Brush.linearGradient(listOf(BalanceStart, BalanceEnd)),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(page.emoji, fontSize = 52.sp)
            }
        }

        Spacer(modifier = Modifier.height(40.dp))

        Text(
            page.title,
            color = TextWhite,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = 40.sp
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            page.body,
            color = TextWhiteSoft,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            lineHeight = 24.sp,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
fun ProfileStep(
    name: String,
    email: String,
    onName: (String) -> Unit,
    onEmail: (String) -> Unit,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Text("Step 1 of 4", color = TextWhiteSoft, fontSize = 13.sp)

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Create your\nprofile",
            color = TextWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 38.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "We use your name to say hello. You can change it here.",
            color = TextWhiteSoft,
            fontSize = 15.sp
        )

        Spacer(modifier = Modifier.height(32.dp))

        OnboardField(name, onName, "Your name")

        Spacer(modifier = Modifier.height(14.dp))

        OnboardField(email, onEmail, "Email (optional)", KeyboardType.Email)

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = onNext,
            enabled = name.isNotBlank(),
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
fun BankStep(onFinish: (String, String) -> Unit) {
    var bank by remember { mutableStateOf("Bank of Baroda") }
    var last4 by remember { mutableStateOf("") }
    val banks = listOf("Bank of Baroda", "SBI", "HDFC Bank", "ICICI Bank", "Axis Bank", "Other")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Text("Step 4 of 4", color = TextWhiteSoft, fontSize = 13.sp)

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Set up your\nbank",
            color = TextWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 38.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Spendwise uses this to recognise your bank alerts. Never enter your full account number.",
            color = TextWhiteSoft,
            fontSize = 15.sp
        )

        Spacer(modifier = Modifier.height(28.dp))

        Text("Your bank", color = TextWhiteSoft, fontSize = 13.sp)

        Spacer(modifier = Modifier.height(8.dp))

        ChoiceChips(options = banks, selected = bank, onSelect = { bank = it })

        Spacer(modifier = Modifier.height(24.dp))

        OnboardField(
            value = last4,
            onChange = { if (it.length <= 4 && it.all { c -> c.isDigit() }) last4 = it },
            label = "Last 4 digits of account",
            keyboard = KeyboardType.Number
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = { onFinish(bank, last4) },
            enabled = last4.length == 4,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentPurple,
                contentColor = Color.White
            )
        ) {
            Text("Finish", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(
            onClick = { onFinish("", "") },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Skip for now", color = TextWhiteSoft)
        }
    }
}

@Composable
fun OnboardField(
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

@Composable
fun ChoiceChips(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { c ->
            val isSelected = c == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) AccentPurple else Overlay.copy(alpha = 0.10f)
                    )
                    .border(
                        1.dp,
                        if (isSelected) AccentPurple else GlassBorder,
                        RoundedCornerShape(50)
                    )
                    .clickable { onSelect(c) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    c,
                    color = if (isSelected) Color.White else TextWhite,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}