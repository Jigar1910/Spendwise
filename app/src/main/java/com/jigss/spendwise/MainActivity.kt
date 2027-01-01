package com.jigss.spendwise

import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jigss.spendwise.data.DetectedPayment
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Context.dataStore by preferencesDataStore(name = "spendwise_data")
val EXTRA_EXPENSES_KEY = doublePreferencesKey("extra_expenses")
val EXTRA_INCOME_KEY = doublePreferencesKey("extra_income")
val MONTHLY_BUDGET_KEY = doublePreferencesKey("monthly_budget")
val TRANSACTIONS_KEY = stringPreferencesKey("transactions")
val MERCHANT_RULES_KEY = stringPreferencesKey("merchant_rules")
val MERCHANT_NAMES_KEY = stringPreferencesKey("merchant_names")

val PAYMENT_CATEGORIES = listOf(
    "Personal use",
    "Food & Dining",
    "Shopping",
    "Transport",
    "Grocery",
    "Bills",
    "Health",
    "Entertainment",
    "Others"
)

data class ExpenseTransaction(
    val title: String,
    val amount: String,
    val isUserAdded: Boolean,
    val category: String = "",
    val isIncome: Boolean = false,
    val time: String = "",
    val message: String = "",
    val note: String = "",
    val photo: String = "",
    val id: Long = 0L,
    val dateMillis: Long = 0L, // full date with the year, 0 when not known
    val cash: Boolean = false // paid in cash, not online
)

fun categoryFor(t: ExpenseTransaction): String =
    if (t.category.isNotBlank()) t.category else categoryOf(t.title)

// Totals, to the nearest rupee: 99.90 is shown as ₹100
fun rupeesRaw(value: Double): String {
    val whole = kotlin.math.floor(kotlin.math.abs(value) + 0.5).toLong()
    val formatted = NumberFormat.getInstance(Locale("en", "IN")).format(whole)
    return if (value < 0 && whole > 0) "-₹$formatted" else "₹$formatted"
}

fun rupees(value: Double): String =
    if (PrivacyState.hidden) "₹ ••••" else rupeesRaw(value)

// One payment, exact with paise: ₹1,234.50
fun amountLabel(amt: Double): String {
    if (amt % 1.0 == 0.0) return rupeesRaw(amt)
    val format = NumberFormat.getInstance(Locale("en", "IN"))
    format.minimumFractionDigits = 2
    format.maximumFractionDigits = 2
    return "₹" + format.format(amt)
}

fun nowLabel(): String =
    SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date())

class MainActivity : ComponentActivity() {

    private var lastStopTime = 0L

    override fun onStop() {
        super.onStop()
        lastStopTime = System.currentTimeMillis()
        SpendWidget.refresh(this)
        if (PrivacyState.pinSet) PrivacyState.hidden = true
    }

    override fun onStart() {
        super.onStart()
        SmsReader.catchUp(this)
        NightSummary.schedule(this)
        // A new PIN or budget changes what the widget shows
        SpendWidget.refresh(this)
        // A monthly budget may have ended while the app was in the background
        if (BudgetState.endMillis > 0L) BudgetState.ensureDefault()
        val away = System.currentTimeMillis() - lastStopTime
        // Choosing a photo opens the gallery, so give it a little more time
        val limit = if (PhotoPick.active) 120_000 else 30_000
        if (lastStopTime > 0 && away > limit && AppLockState.enabled) {
            AppLockState.locked = true
        }
    }

    // The app was already open when our payment alert was tapped
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OpenRequest.EXTRA, false)) OpenRequest.payments = true
        if (intent.getBooleanExtra(OpenRequest.EXTRA_ADD, false)) OpenRequest.add = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The recent apps page does not show a picture of your money (Android 13 and newer)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        if (savedInstanceState == null && intent.getBooleanExtra(OpenRequest.EXTRA, false)) {
            OpenRequest.payments = true
        }
        if (savedInstanceState == null && intent.getBooleanExtra(OpenRequest.EXTRA_ADD, false)) {
            OpenRequest.add = true
        }
        ThemeState.systemDark =
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        // Read here, so the first screen already has the chosen colour
        ThemeState.usePalette(savedPalette(this))
        setContent {
            SpendwiseTheme {
                AppRoot()
            }
        }
    }
}

@Composable
fun SpendwiseHomeScreen(userName: String = "") {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transactions = remember {
        mutableStateListOf<ExpenseTransaction>()
    }
    var extraExpenses by remember { mutableStateOf(0.0) }
    var extraIncome by remember { mutableStateOf(0.0) }
    var monthlyBudget by remember { mutableStateOf(20000.0) }
    val merchantRules = remember { mutableStateMapOf<String, String>() }
    // Names you gave to UPI IDs, like "shop@ybl" to "Canteen"
    val merchantNames = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(context) {
        val preferences = context.dataStore.data.first()
        extraExpenses = preferences[EXTRA_EXPENSES_KEY] ?: 0.0
        extraIncome = preferences[EXTRA_INCOME_KEY] ?: 0.0
        monthlyBudget = preferences[MONTHLY_BUDGET_KEY] ?: 20000.0
        BudgetState.startMillis = preferences[BUDGET_START_KEY] ?: 0L
        BudgetState.endMillis = preferences[BUDGET_END_KEY] ?: 0L
        BudgetState.ensureDefault()
        BudgetAlertState.lastLevel = preferences[BUDGET_ALERT_LEVEL_KEY] ?: 0
        BudgetAlertState.lastPeriod = preferences[BUDGET_ALERT_PERIOD_KEY] ?: 0L
        BudgetAlertState.ready = true
        SavingsState.load(preferences)
        val saved = TransactionStore.load(context)
        val savedIds = saved.map { it.id }.toSet()
        // Keep anything added while the saved list was still loading
        val addedMeanwhile = transactions.filter { it.id !in savedIds }
        transactions.clear()
        transactions.addAll(saved + addedMeanwhile)
        cleanUpPhotos(context, transactions.map { it.photo }.toSet())

        val savedRules = preferences[MERCHANT_RULES_KEY]
        if (!savedRules.isNullOrBlank()) {
            savedRules.split("\n").forEach { row ->
                val p = row.split("|||", limit = 2)
                if (p.size == 2) merchantRules[p[0]] = p[1]
            }
        }
        preferences[MERCHANT_NAMES_KEY]?.split("\n")?.forEach { row ->
            val p = row.split("|||", limit = 2)
            if (p.size == 2) merchantNames[p[0]] = p[1]
        }

        // Get changes from the online backup, if you are logged in
        CloudBackup.syncQuietly(context)
    }

    // The online backup changed something, so load it again
    val backupChanges by TransactionStore.changes.collectAsState()
    val changesAtStart = remember { TransactionStore.changes.value }
    LaunchedEffect(backupChanges) {
        if (backupChanges == changesAtStart) return@LaunchedEffect
        val before = transactions.map { it.id }.toSet()
        val saved = TransactionStore.load(context)
        val savedIds = saved.map { it.id }.toSet()
        val addedMeanwhile = transactions.filter { it.id !in savedIds && it.id !in before }
        transactions.clear()
        transactions.addAll(saved + addedMeanwhile)
        val preferences = context.dataStore.data.first()
        monthlyBudget = preferences[MONTHLY_BUDGET_KEY] ?: monthlyBudget
        BudgetState.startMillis = preferences[BUDGET_START_KEY] ?: 0L
        BudgetState.endMillis = preferences[BUDGET_END_KEY] ?: 0L
        BudgetState.ensureDefault()
    }

    var showExpenseDialog by remember { mutableStateOf(false) }
    var showIncomeDialog by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var currentTab by remember { mutableStateOf(0) }
    var showSavings by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var showUdhaar by remember { mutableStateOf(false) }
    // A found payment that was udhaar, with the name typed on its card
    var udhaarPayment by remember { mutableStateOf<Pair<DetectedPayment, String>?>(null) }
    var spendCash by remember { mutableStateOf(false) } // the expense sheet starts with Cash
    var editingTx by remember { mutableStateOf<ExpenseTransaction?>(null) }
    val tap = rememberTap()
    val strongTap = rememberTap(strong = true)
    BackHandler(enabled = currentTab != 0) { currentTab = 0 }
    var selectedTx by remember { mutableStateOf<ExpenseTransaction?>(null) }

    // Payments found in bank messages, waiting for Yes or No
    var pending by remember { mutableStateOf<List<DetectedPayment>>(emptyList()) }
    val paymentChanges by PaymentStore.changes.collectAsState()
    LaunchedEffect(paymentChanges) { pending = PaymentStore.waiting(context) }

    // Opened from our own alert
    LaunchedEffect(OpenRequest.payments) {
        if (OpenRequest.payments) {
            showNotifications = true
            OpenRequest.payments = false
        }
    }

    // The + button of the home screen widget
    LaunchedEffect(OpenRequest.add) {
        if (OpenRequest.add) {
            showExpenseDialog = true
            OpenRequest.add = false
        }
    }

    // Saves the totals, budget and category rules. Transactions are saved by TransactionStore.
    val persist: () -> Unit = {
        val savedRules = merchantRules.entries.joinToString(separator = "\n") {
            "${it.key}|||${it.value}"
        }
        val savedNames = merchantNames.entries.joinToString(separator = "\n") {
            "${it.key}|||${it.value}"
        }
        val expensesNow = extraExpenses
        val incomeNow = extraIncome
        val budgetNow = monthlyBudget

        scope.launch {
            context.dataStore.edit { preferences ->
                preferences[EXTRA_EXPENSES_KEY] = expensesNow
                preferences[EXTRA_INCOME_KEY] = incomeNow
                preferences[MONTHLY_BUDGET_KEY] = budgetNow
                preferences[BUDGET_START_KEY] = BudgetState.startMillis
                preferences[BUDGET_END_KEY] = BudgetState.endMillis
                preferences[MERCHANT_RULES_KEY] = savedRules
                preferences[MERCHANT_NAMES_KEY] = savedNames
            }
        }
    }

    val saveExpense: (String, Double, String, String?, String, String, Boolean) -> Unit =
        { title, amt, category, rememberKey, time, message, cash ->
            extraExpenses += amt
            val tx = ExpenseTransaction(
                title, amountLabel(amt), true, category, false, time, message,
                id = TransactionStore.newId(),
                dateMillis = if (time == nowLabel()) System.currentTimeMillis()
                else parseTimeLabel(time) ?: System.currentTimeMillis(),
                cash = cash
            )
            transactions.add(tx)
            TransactionStore.save(context, tx)
            if (rememberKey != null && category != "Personal use") {
                merchantRules[rememberKey] = category
            }
            persist()
        }

    var undoTx by remember { mutableStateOf<ExpenseTransaction?>(null) }
    var undoIndex by remember { mutableStateOf(0) }

    val deleteTx: (ExpenseTransaction) -> Unit = { tx ->
        val index = transactions.indexOf(tx)
        if (index >= 0) {
            if (tx.isUserAdded) {
                val amt = amountToDouble(tx.amount)
                if (tx.isIncome) {
                    extraIncome = (extraIncome - amt).coerceAtLeast(0.0)
                } else {
                    extraExpenses = (extraExpenses - amt).coerceAtLeast(0.0)
                }
            }
            transactions.removeAt(index)
            TransactionStore.delete(context, tx)
            persist()
            undoTx = tx
            undoIndex = index
        }
    }

    val undoDelete: () -> Unit = {
        val tx = undoTx
        if (tx != null) {
            if (tx.isUserAdded) {
                val amt = amountToDouble(tx.amount)
                if (tx.isIncome) {
                    extraIncome += amt
                } else {
                    extraExpenses += amt
                }
            }
            transactions.add(undoIndex.coerceAtMost(transactions.size), tx)
            TransactionStore.save(context, tx)
            persist()
            undoTx = null
        }
    }

    val updateTx: (ExpenseTransaction, ExpenseTransaction) -> Unit = { old, changed ->
        // A new date was picked, so work out its full date again
        val updated = if (changed.time == old.time) changed
        else changed.copy(dateMillis = parseTimeLabel(changed.time) ?: 0L)
        val index = transactions.indexOf(old)
        if (index >= 0) {
            if (old.isUserAdded) {
                val delta = amountToDouble(updated.amount) - amountToDouble(old.amount)
                if (old.isIncome) {
                    extraIncome = (extraIncome + delta).coerceAtLeast(0.0)
                } else {
                    extraExpenses = (extraExpenses + delta).coerceAtLeast(0.0)
                }
            }
            if (!updated.isIncome && updated.category.isNotBlank() &&
                updated.category != "Personal use" && updated.category != old.category
            ) {
                merchantRules[old.title] = updated.category
            }
            transactions[index] = updated
            TransactionStore.save(context, updated)
            persist()
        }
    }

    val saveIncome: (String, Double, Long, String) -> Unit = { title, amt, date, message ->
        extraIncome += amt
        val tx = ExpenseTransaction(
            title, amountLabel(amt), true, "Income", true,
            timeLabel(date), message,
            id = TransactionStore.newId(),
            dateMillis = date
        )
        transactions.add(tx)
        TransactionStore.save(context, tx)
        persist()
    }

    Box(modifier = Modifier.fillMaxSize()) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .themeBackground()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp, top = 36.dp)
        ) {

            HomeHeader(
                userName = userName,
                hasNotifications = pending.isNotEmpty(),
                onHub = {
                    tap()
                    currentTab = 3
                },
                onNotifications = { showNotifications = true }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Today's spending card
            TodaySpendCard(transactions = transactions)

            Spacer(modifier = Modifier.height(16.dp))

            // Quick buttons
            HomeQuickRow(
                transactions = transactions,
                budget = monthlyBudget,
                onExpense = { showExpenseDialog = true },
                onIncome = { showIncomeDialog = true },
                onBudget = { showBudgetDialog = true }
            )

            Spacer(modifier = Modifier.height(12.dp))

            HomeLinkCard(
                "Split with friends", "Describe a trip, see who owes whom",
                Icons.Rounded.Groups, ThemeState.palette.tints[1], Modifier.fillMaxWidth()
            ) {
                tap()
                showSplit = true
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeLinkCard(
                    "Report card", "Your month",
                    Icons.Rounded.Assessment, ThemeState.palette.tints[0], Modifier.weight(1f), small = true
                ) {
                    tap()
                    showReport = true
                }
                HomeLinkCard(
                    "Udhaar", "Lent, taken",
                    Icons.Rounded.SwapHoriz, ThemeState.palette.tints[3], Modifier.weight(1f), small = true
                ) {
                    tap()
                    showUdhaar = true
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            ExpenseBreakdownSection(
                transactions = transactions,
                budget = monthlyBudget
            )

            Spacer(modifier = Modifier.height(24.dp))

            RecentTransactionsSection(
                transactions = transactions,
                onOpen = { selectedTx = it },
                onViewAll = { currentTab = 1 }
            )

            Spacer(modifier = Modifier.height(140.dp))
        }

        Crossfade(
            targetState = currentTab,
            animationSpec = tween(250),
            label = "tabs"
        ) { tab ->
            when (tab) {
                1 -> HistoryScreenPro(
                    transactions = transactions,
                    onOpen = { selectedTx = it },
                    onDelete = deleteTx,
                    onSpendCash = {
                        tap()
                        spendCash = true
                        showExpenseDialog = true
                    }
                )
                2 -> AnalyticsScreenPro(
                    transactions = transactions,
                    budget = monthlyBudget
                )
                3 -> MyHubScreen(
                    transactions = transactions,
                    onOpen = { selectedTx = it },
                    onBack = { currentTab = 0 }
                )
                else -> Box(modifier = Modifier)
            }
        }

        BottomBar(
            selected = currentTab,
            onSelect = {
                tap()
                if (it == 4) showSavings = true else currentTab = it
            },
            onAddClick = {
                tap()
                showExpenseDialog = true
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        SlidePage(visible = showSavings) {
            SavingsScreen(
                transactions = transactions,
                onBack = { showSavings = false }
            )
        }
        SlidePage(visible = showSplit) {
            SplitScreen(onBack = { showSplit = false })
        }
        SlidePage(visible = showReport) {
            ReportScreen(transactions = transactions, onBack = { showReport = false })
        }
        SlidePage(visible = showUdhaar) {
            UdhaarScreen(onBack = { showUdhaar = false })
        }

        // Colourful transaction page
        TransactionDetailHost(
            tx = selectedTx,
            transactions = transactions,
            onEdit = { editingTx = it },
            onDelete = {
                strongTap()
                deleteTx(it)
                selectedTx = null
            },
            onPhotoChange = { old, photo ->
                updateTx(old, old.copy(photo = photo))
                selectedTx = transactions.firstOrNull { it.id == old.id }
            },
            onCashChange = { old, cash ->
                tap()
                updateTx(old, old.copy(cash = cash))
                selectedTx = transactions.firstOrNull { it.id == old.id }
            },
            onClose = { selectedTx = null }
        )

        if (undoTx != null) {
            LaunchedEffect(undoTx) {
                delay(5000)
                undoTx = null
            }
            UndoBar(
                onUndo = undoDelete,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        if (showNotifications) {
            PaymentsScreen(
                payments = pending,
                transactions = transactions,
                categoryRules = merchantRules,
                names = merchantNames,
                onBack = { showNotifications = false },
                onYes = { p, typedName, category ->
                    strongTap()
                    val amount = p.amountPaise / 100.0
                    val name = typedName.replace("|||", " ").replace("\n", " ").trim()
                    if (p.isIncome) {
                        saveIncome(name.ifBlank { "Money received" }, amount, p.dateMillis, p.message)
                    } else {
                        if (name.isNotBlank() && p.payee.isNotBlank()) merchantNames[p.payee] = name
                        saveExpense(
                            name.ifBlank { p.payee.ifBlank { "Unknown payment" } }, amount, category,
                            if (category.isBlank() || p.payee.isBlank()) null else p.payee,
                            timeLabel(p.dateMillis), p.message, false
                        )
                    }
                    pending = pending.filter { it.ref != p.ref }
                    PaymentStore.markHandled(context, p.ref)
                },
                onCash = { p ->
                    strongTap()
                    pending = pending.filter { it.ref != p.ref }
                    scope.launch {
                        CashStore.add(context, p.amountPaise, "From ATM", p.dateMillis)
                        PaymentStore.markHandled(context, p.ref)
                    }
                },
                onUdhaar = { p, name -> udhaarPayment = p to name },
                onNo = { p ->
                    tap()
                    pending = pending.filter { it.ref != p.ref }
                    PaymentStore.markHandled(context, p.ref)
                }
            )
        }
    }

    udhaarPayment?.let { (p, name) ->
        UdhaarFromPayment(
            paise = p.amountPaise,
            isIncome = p.isIncome,
            person = name,
            onDismiss = { udhaarPayment = null }
        ) { person, kind, paise, note ->
            strongTap()
            udhaarPayment = null
            pending = pending.filter { it.ref != p.ref }
            scope.launch {
                UdhaarStore.add(context, person, kind, paise, note, false, p.dateMillis)
                PaymentStore.markHandled(context, p.ref)
            }
        }
    }

    if (showExpenseDialog) {
        ExpenseSheet(
            learned = merchantRules,
            startWithCash = spendCash,
            onDismiss = {
                showExpenseDialog = false
                spendCash = false
            }
        ) { name, amt, category, cash ->
            strongTap()
            // Remember the category when it was picked by hand
            val rememberKey = if (category.isBlank()) null else name
            saveExpense(name, amt, category, rememberKey, nowLabel(), "Added manually in the app.", cash)
            showExpenseDialog = false
            spendCash = false
        }
    }

    if (showIncomeDialog) {
        IncomeSheet(
            title = "Add Income",
            nameLabel = "Source (for example Salary)",
            confirmLabel = "Add Income",
            onDismiss = { showIncomeDialog = false }
        ) { name, amt ->
            saveIncome(name, amt, System.currentTimeMillis(), "Added manually in the app.")
            showIncomeDialog = false
        }
    }

    BudgetWatcher(transactions = transactions, budget = monthlyBudget)
    CategoryBudgetWatcher(transactions = transactions)

    if (showBudgetDialog) {
        BudgetSheet(
            initialAmount = monthlyBudget,
            transactions = transactions,
            onDismiss = { showBudgetDialog = false }
        ) { amount, start, end ->
            monthlyBudget = amount
            BudgetState.startMillis = start
            BudgetState.endMillis = end
            persist()
            CloudBackup.saveBudget(context, amount, start, end)
            showBudgetDialog = false
        }
    }

    editingTx?.let { old ->
        EditTransactionSheet(
            tx = old,
            onDismiss = { editingTx = null },
            onSave = { updated ->
                strongTap()
                updateTx(old, updated)
                if (selectedTx?.id == old.id) {
                    selectedTx = transactions.firstOrNull { it.id == old.id }
                }
                editingTx = null
            }
        )
    }
}

@Composable
fun HomeHeader(
    userName: String,
    hasNotifications: Boolean,
    onHub: () -> Unit,
    onNotifications: () -> Unit
) {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val sign = when {
        hour < 12 -> "☀️"
        hour < 17 -> "🌤️"
        hour < 19 -> "🌇"
        else -> "🌙"
    }
    val firstLetter = userName.trim().firstOrNull()?.uppercase()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // My Hub
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(BalanceStart, BalanceEnd)))
                .clickable(onClickLabel = "Open My Hub") { onHub() },
            contentAlignment = Alignment.Center
        ) {
            if (firstLetter == null) {
                Icon(
                    Icons.Rounded.Person,
                    contentDescription = "My Hub",
                    tint = Color.White
                )
            } else {
                Text(
                    firstLetter,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Greeting
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "${greetingNow()} $sign",
                color = if (userName.isBlank()) TextWhite else TextWhiteSoft,
                fontSize = if (userName.isBlank()) 20.sp else 14.sp,
                fontWeight = if (userName.isBlank()) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            if (userName.isNotBlank()) {
                Text(
                    userName,
                    color = TextWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Notifications
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(GlassFill)
                .border(1.dp, GlassBorder, CircleShape)
                .clickable { onNotifications() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Notifications,
                contentDescription = "Notifications",
                tint = TextWhite
            )
            if (hasNotifications) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(9.dp)
                        .background(ExpenseRed, CircleShape)
                )
            }
        }
    }
}

fun amountToDouble(text: String): Double =
    text.replace("₹", "").replace(",", "").trim().toDoubleOrNull() ?: 0.0

// Opens a page from the home page. Same style as the quick buttons above it.
@Composable
private fun HomeLinkCard(
    title: String,
    text: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    val touches = remember { MutableInteractionSource() }
    val scale = pressScale(touches)
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.06f))
                )
            )
            .border(1.dp, tint.copy(alpha = 0.35f), shape)
            .clickable(
                interactionSource = touches,
                indication = LocalIndication.current
            ) { onClick() }
            .padding(horizontal = if (small) 10.dp else 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(tint.copy(alpha = 0.22f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.width(if (small) 8.dp else 12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = TextWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text,
                color = TextWhiteSoft,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = GlassFill),
        border = BorderStroke(1.dp, GlassBorder),
        content = content
    )
}

@Composable
fun TransactionItem(
    title: String,
    amount: String,
    category: String,
    isIncome: Boolean,
    onClick: () -> Unit
) {
    val cat = when {
        isIncome -> "Income"
        category.isBlank() -> categoryOf(title)
        else -> category
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(categoryTint(cat).copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CategoryIcon(cat, 22)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = TextWhite,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
                Text(cat, color = TextWhiteSoft, fontSize = 12.sp)
            }

            Text(
                maskIf(if (isIncome) "+$amount" else "−$amount"),
                color = if (isIncome) IncomeGreen else TextWhite,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun BottomBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(top = 26.dp)
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(30.dp))
                .clip(RoundedCornerShape(30.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(30.dp))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarItem(Icons.Rounded.Home, "Home", selected == 0, Modifier.weight(1f)) { onSelect(0) }
            BarItem(Icons.Rounded.History, "Spends", selected == 1, Modifier.weight(1f)) { onSelect(1) }
            Spacer(modifier = Modifier.weight(1f))
            BarItem(Icons.Rounded.Analytics, "Analytics", selected == 2, Modifier.weight(1f)) { onSelect(2) }
            BarItem(Icons.Rounded.Savings, "Savings", selected == 4, Modifier.weight(1f)) { onSelect(4) }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .shadow(
                    14.dp,
                    CircleShape,
                    ambientColor = AccentPurple,
                    spotColor = AccentPurple
                )
                .size(60.dp)
                .background(
                    Brush.linearGradient(listOf(BalanceStart, BalanceEnd)),
                    CircleShape
                )
                .border(4.dp, GradientBottom, CircleShape)
                .clickable { onAddClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "Add expense",
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
fun BarItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint by animateColorAsState(
        targetValue = if (selected) AccentText else TextWhiteSoft,
        label = "tint"
    )
    val pill by animateColorAsState(
        targetValue = if (selected) AccentPurple.copy(alpha = 0.35f) else Color.Transparent,
        label = "pill"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.25f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "scale"
    )
    val lift by animateDpAsState(
        targetValue = if (selected) (-3).dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "lift"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .offset(y = lift)
                .clip(RoundedCornerShape(14.dp))
                .background(pill)
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
            )
        }
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

val ONBOARDED_KEY = androidx.datastore.preferences.core.booleanPreferencesKey("onboarded")
val USER_NAME_KEY = stringPreferencesKey("user_name")
val USER_EMAIL_KEY = stringPreferencesKey("user_email")
val USER_BANK_KEY = stringPreferencesKey("user_bank")
val USER_LAST4_KEY = stringPreferencesKey("user_last4")

fun greetingNow(): String {
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when {
        hour < 12 -> "Good Morning"
        hour < 17 -> "Good Afternoon"
        else -> "Good Evening"
    }
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var onboarded by remember { mutableStateOf(false) }
    var userName by remember { mutableStateOf("") }
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(2200)
        showSplash = false
    }

    LaunchedEffect(context) {
        val prefs = context.dataStore.data.first()
        onboarded = prefs[ONBOARDED_KEY] ?: false
        userName = prefs[USER_NAME_KEY] ?: ""
        ThemeState.mode = prefs[THEME_KEY] ?: "system"
        prefs[PALETTE_KEY]?.let { key ->
            ThemeState.usePalette(key)
            savePalette(context, key)
        }
        loadPrivacy(prefs)
        CloudBackup.refresh(context)
        AppLockState.enabled = prefs[APP_LOCK_KEY] ?: false
        AppLockState.locked = AppLockState.enabled

        loaded = true
    }

    if (!loaded || showSplash) {
        SplashScreen()
    } else if (!onboarded) {
        OnboardingFlow { name, email, bank, last4 ->
            userName = name
            onboarded = true
            scope.launch {
                context.dataStore.edit { p ->
                    p[ONBOARDED_KEY] = true
                    p[USER_NAME_KEY] = name
                    p[USER_EMAIL_KEY] = email
                    p[USER_BANK_KEY] = bank
                    p[USER_LAST4_KEY] = last4
                }
            }
        }
    } else {
        if (AppLockState.enabled && AppLockState.locked) {
            LockScreen(onUnlocked = { AppLockState.locked = false })
        } else {
            SpendwiseHomeScreen(userName = userName)
        }
    }
}
fun categoryTint(cat: String): Color {
    val tints = ThemeState.palette.tints
    return when (cat) {
        "Income" -> IncomeGreen
        "Food & Dining" -> tints[3]
        "Shopping" -> tints[4]
        "Transport" -> tints[1]
        "Entertainment" -> tints[2]
        "Grocery" -> tints[5]
        "Bills" -> tints[6]
        "Health" -> tints[7]
        "Personal use" -> AccentText
        else -> Color(0xFF94A3B8)
    }
}