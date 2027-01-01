package com.jigss.spendwise

import android.app.DatePickerDialog
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil

val SAVINGS_GOALS_KEY = stringPreferencesKey("savings_goals")
val CAT_BUDGETS_KEY = stringPreferencesKey("category_budgets")

data class SavingsGoal(
    val id: Long,
    val name: String,
    val target: Double,
    val saved: Double,
    val deadline: Long
)

object SavingsState {
    val goals = mutableStateListOf<SavingsGoal>()
    val catBudgets = mutableStateMapOf<String, Double>()

    private fun clean(s: String) = s.replace("|||", " ").replace("\n", " ")

    fun load(p: Preferences) {
        goals.clear()
        catBudgets.clear()

        val g = p[SAVINGS_GOALS_KEY]
        if (!g.isNullOrBlank()) {
            g.split("\n").forEach { row ->
                val x = row.split("|||")
                if (x.size >= 5) {
                    goals.add(
                        SavingsGoal(
                            x[0].toLongOrNull() ?: 0L,
                            x[1],
                            x[2].toDoubleOrNull() ?: 0.0,
                            x[3].toDoubleOrNull() ?: 0.0,
                            x[4].toLongOrNull() ?: 0L
                        )
                    )
                }
            }
        }

        val c = p[CAT_BUDGETS_KEY]
        if (!c.isNullOrBlank()) {
            c.split("\n").forEach { row ->
                val x = row.split("|||")
                if (x.size >= 2) catBudgets[x[0]] = x[1].toDoubleOrNull() ?: 0.0
            }
        }
    }

    fun encodeGoals(): String = goals.joinToString("\n") {
        "${it.id}|||${clean(it.name)}|||${it.target}|||${it.saved}|||${it.deadline}"
    }

    fun encodeBudgets(): String = catBudgets.entries.joinToString("\n") {
        "${it.key}|||${it.value}"
    }
}

fun saveSavings(context: Context, scope: CoroutineScope) {
    val g = SavingsState.encodeGoals()
    val b = SavingsState.encodeBudgets()
    scope.launch {
        context.dataStore.edit {
            it[SAVINGS_GOALS_KEY] = g
            it[CAT_BUDGETS_KEY] = b
        }
    }
}

private fun inPeriod(t: ExpenseTransaction): Boolean {
    val ms = txMillis(t) ?: return false
    return ms in BudgetState.startMillis..BudgetState.endMillis
}

private fun categorySpent(list: List<ExpenseTransaction>, cat: String): Double =
    list.filter { !it.isIncome && categoryFor(it) == cat && inPeriod(it) }
        .sumOf { amountToDouble(it.amount) }

private fun goalHint(goal: SavingsGoal): String {
    val remaining = (goal.target - goal.saved).coerceAtLeast(0.0)
    if (goal.target > 0 && goal.saved >= goal.target) return "Goal reached. Well done!"
    if (goal.deadline > 0) {
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        val daysLeft = ceil((goal.deadline - System.currentTimeMillis()) / 86_400_000.0).toInt()
        if (daysLeft <= 0) return "Target date passed · ${rupees(remaining)} to go"
        val weeks = ceil(daysLeft / 7.0).toInt().coerceAtLeast(1)
        return "Save ${rupees(remaining / weeks)} a week to reach it by ${fmt.format(goal.deadline)}"
    }
    return "${rupees(remaining)} to go"
}

private val GOAL_IDEAS = listOf("New phone", "Trip", "Emergency fund", "Laptop", "Bike")
private val AMOUNT_IDEAS = listOf(500.0, 1000.0, 5000.0)
private val AmberTone = Color(0xFFF59E0B)

// ---------------- Savings screen ----------------

@Composable
fun SavingsScreen(transactions: List<ExpenseTransaction>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var goalSheet by remember { mutableStateOf(false) }
    var editGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var moneyGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var withdraw by remember { mutableStateOf(false) }
    var deleteGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var budgetSheet by remember { mutableStateOf(false) }
    var editCat by remember { mutableStateOf<String?>(null) }

    val incomePeriod = transactions
        .filter { it.isIncome && inPeriod(it) }
        .sumOf { amountToDouble(it.amount) }
    val spentPeriod = BudgetState.spentIn(transactions)
    val net = incomePeriod - spentPeriod
    val rate = if (incomePeriod > 0) (net / incomePeriod * 100).toInt() else null
    val inGoals = SavingsState.goals.sumOf { it.saved }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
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
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        "Savings",
                        color = TextWhite,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text("Goals, budgets and net savings", color = TextWhiteSoft, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ---- Net savings hero ----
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Net savings",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 14.sp
                            )
                            Text(
                                BudgetState.label(),
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                        EyeToggle()
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        rupees(net),
                        color = Color.White,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            when {
                                rate == null -> "Add income to see your savings rate"
                                net >= 0 -> "You kept $rate% of your income"
                                else -> "You spent more than you earned"
                            },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Income", rupees(incomePeriod))
                        MiniStat("Spent", rupees(spentPeriod))
                        MiniStat("In goals", rupees(inGoals))
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // ---- Goals ----
            SectionHeader("Savings goals", "New goal") {
                editGoal = null
                goalSheet = true
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (SavingsState.goals.isEmpty()) {
                EmptyCard("No goals yet. Tap New goal and pick something to save for, like a phone or a trip.")
            }

            SavingsState.goals.forEach { goal ->
                key(goal.id) {
                    GoalCard(
                        goal = goal,
                        onAdd = {
                            withdraw = false
                            moneyGoal = goal
                        },
                        onWithdraw = {
                            withdraw = true
                            moneyGoal = goal
                        },
                        onEdit = {
                            editGoal = goal
                            goalSheet = true
                        },
                        onDelete = { deleteGoal = goal }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ---- Category budgets ----
            SectionHeader("Category budgets", "Add") {
                editCat = null
                budgetSheet = true
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                "Counts expenses inside your budget period.",
                color = TextWhiteSoft,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (SavingsState.catBudgets.isEmpty()) {
                EmptyCard("No category budgets yet. For example, limit Food & Dining to ₹2,000.")
            }

            SavingsState.catBudgets.entries.sortedBy { it.key }.forEach { entry ->
                CatBudgetRow(
                    cat = entry.key,
                    limit = entry.value,
                    spent = categorySpent(transactions, entry.key),
                    onClick = {
                        editCat = entry.key
                        budgetSheet = true
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }

    // ---- sheets and dialogs ----

    if (goalSheet) {
        GoalSheet(
            initial = editGoal,
            onDismiss = {
                goalSheet = false
                editGoal = null
            },
            onSave = { name, target, deadline ->
                val g = editGoal
                if (g == null) {
                    SavingsState.goals.add(
                        SavingsGoal(System.currentTimeMillis(), name, target, 0.0, deadline)
                    )
                } else {
                    val i = SavingsState.goals.indexOfFirst { it.id == g.id }
                    if (i >= 0) {
                        SavingsState.goals[i] =
                            g.copy(name = name, target = target, deadline = deadline)
                    }
                }
                saveSavings(context, scope)
                goalSheet = false
                editGoal = null
            }
        )
    }

    moneyGoal?.let { g ->
        MoneySheet(
            title = if (withdraw) "Withdraw from ${g.name}" else "Add to ${g.name}",
            subtitle = if (withdraw) "How much are you taking out?" else "How much are you putting in?",
            confirmLabel = if (withdraw) "Withdraw" else "Add money",
            onDismiss = { moneyGoal = null },
            onConfirm = { amt ->
                val i = SavingsState.goals.indexOfFirst { it.id == g.id }
                if (i >= 0) {
                    val cur = SavingsState.goals[i]
                    val newSaved =
                        if (withdraw) (cur.saved - amt).coerceAtLeast(0.0) else cur.saved + amt
                    SavingsState.goals[i] = cur.copy(saved = newSaved)
                    saveSavings(context, scope)
                }
                moneyGoal = null
            }
        )
    }

    deleteGoal?.let { g ->
        Dialog(onDismissRequest = { deleteGoal = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(PanelColor)
                    .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                    .padding(24.dp)
            ) {
                Text(
                    "Delete goal?",
                    color = TextWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "\"${g.name}\" and its saved progress will be removed.",
                    color = TextWhiteSoft,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { deleteGoal = null },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Keep it", color = TextWhite)
                    }
                    Button(
                        onClick = {
                            SavingsState.goals.removeAll { it.id == g.id }
                            saveSavings(context, scope)
                            deleteGoal = null
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExpenseRed,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Delete")
                    }
                }
            }
        }
    }

    if (budgetSheet) {
        CatBudgetSheet(
            initialCat = editCat,
            initialLimit = editCat?.let { SavingsState.catBudgets[it] },
            onDismiss = {
                budgetSheet = false
                editCat = null
            },
            onSave = { cat, limit ->
                SavingsState.catBudgets[cat] = limit
                saveSavings(context, scope)
                budgetSheet = false
                editCat = null
            },
            onRemove = {
                val c = editCat
                if (c != null) SavingsState.catBudgets.remove(c)
                saveSavings(context, scope)
                budgetSheet = false
                editCat = null
            }
        )
    }
}

// ---------------- small pieces ----------------

@Composable
private fun MiniStat(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionHeader(title: String, action: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = TextWhite,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(AccentPurple.copy(alpha = 0.12f))
                .border(1.dp, AccentPurple.copy(alpha = 0.30f), RoundedCornerShape(50))
                .clickable { onAction() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = null,
                tint = AccentText,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(action, color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EmptyCard(text: String) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(AccentPurple.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Savings,
                    contentDescription = null,
                    tint = AccentText,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(text, color = TextWhiteSoft, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun SvBar(progress: Float, color: Color) {
    val p by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(600),
        label = "svbar"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(50))
            .background(Overlay.copy(alpha = 0.10f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(p)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

@Composable
private fun GoalCard(
    goal: SavingsGoal,
    onAdd: () -> Unit,
    onWithdraw: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val progress =
        if (goal.target > 0) (goal.saved / goal.target).toFloat().coerceIn(0f, 1f) else 0f
    val reached = goal.target > 0 && goal.saved >= goal.target
    val tone = if (reached) IncomeGreen else AccentPurple

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(tone.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (reached) Icons.Rounded.CheckCircle else Icons.Rounded.Savings,
                        contentDescription = null,
                        tint = if (reached) IncomeGreen else AccentText,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Text(
                    goal.name,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tone.copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        "${(progress * 100).toInt()}%",
                        color = if (reached) IncomeGreen else AccentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    rupees(goal.saved),
                    color = TextWhite,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    " of ${rupees(goal.target)}",
                    color = TextWhiteSoft,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SvBar(progress, tone)

            Spacer(modifier = Modifier.height(10.dp))

            Text(goalHint(goal), color = TextWhiteSoft, fontSize = 12.sp, lineHeight = 17.sp)

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onAdd,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPurple,
                        contentColor = Color.White
                    )
                ) {
                    Text("Add money", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = onWithdraw,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GlassBorder)
                ) {
                    Text("Withdraw", color = TextWhite, fontSize = 13.sp)
                }

                IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "Edit",
                        tint = TextWhiteSoft,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete",
                        tint = ExpenseRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CatBudgetRow(cat: String, limit: Double, spent: Double, onClick: () -> Unit) {
    val progress = if (limit > 0) (spent / limit).toFloat().coerceIn(0f, 1f) else 0f
    val tone = when {
        spent >= limit -> ExpenseRed
        spent >= limit * 0.8 -> AmberTone
        else -> IncomeGreen
    }
    val message = when {
        spent >= limit -> "Over by ${rupees(spent - limit)}"
        else -> "${rupees(limit - spent)} left"
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        cat,
                        color = TextWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${rupees(spent)} of ${rupees(limit)}",
                        color = TextWhiteSoft,
                        fontSize = 12.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tone.copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        message,
                        color = tone,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            SvBar(progress, tone)
        }
    }
}

// ---------------- bottom sheets ----------------

@Composable
private fun svFieldColors() = OutlinedTextFieldDefaults.colors(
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
private fun SvSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = PanelColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                title,
                color = TextWhite,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(subtitle, color = TextWhiteSoft, fontSize = 14.sp)

            Spacer(modifier = Modifier.height(16.dp))

            content()
        }
    }
}

@Composable
private fun AmountField(value: String, onChange: (String) -> Unit, tint: Color) {
    OutlinedTextField(
        value = value,
        onValueChange = { v ->
            if (Regex("^\\d{0,9}(\\.\\d{0,2})?$").matches(v)) onChange(v)
        },
        modifier = Modifier.fillMaxWidth(),
        textStyle = TextStyle(
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = TextWhite
        ),
        prefix = {
            Text("₹", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = tint)
        },
        placeholder = {
            Text("0", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(18.dp),
        colors = svFieldColors()
    )
}

@Composable
private fun SvChip(text: String, selected: Boolean, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) tint else tint.copy(alpha = 0.10f))
            .border(
                1.dp,
                if (selected) tint else GlassBorder,
                RoundedCornerShape(50)
            )
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text,
            color = if (selected) Color.White else TextWhite,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun SvPrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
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
private fun CatPick(
    cat: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val tint = categoryTint(cat)
    Column(
        modifier = Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(tint.copy(alpha = if (isSelected) 0.28f else 0.12f), CircleShape)
                .border(
                    if (isSelected) 2.dp else 1.dp,
                    if (isSelected) tint else GlassBorder,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            CategoryIcon(cat, 24)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            cat,
            color = if (isSelected) TextWhite else TextWhiteSoft,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun GoalSheet(
    initial: SavingsGoal?,
    onDismiss: () -> Unit,
    onSave: (String, Double, Long) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var target by remember { mutableStateOf(initial?.let { it.target.toLong().toString() } ?: "") }
    var deadline by remember { mutableStateOf(initial?.deadline ?: 0L) }
    val fmt = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }

    val t = target.toDoubleOrNull() ?: 0.0
    val canSave = name.isNotBlank() && t > 0

    SvSheet(
        title = if (initial == null) "New savings goal" else "Edit goal",
        subtitle = "What are you saving for, and how much do you need?",
        onDismiss = onDismiss
    ) {
        AmountField(value = target, onChange = { target = it }, tint = AccentText)

        Spacer(modifier = Modifier.height(14.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Goal name") },
            placeholder = { Text("For example: New phone") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = svFieldColors()
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GOAL_IDEAS.forEach { idea ->
                SvChip(
                    text = idea,
                    selected = name.trim().equals(idea, ignoreCase = true),
                    tint = AccentPurple
                ) { name = idea }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            "Target date (optional)",
            color = TextWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Overlay.copy(alpha = 0.05f))
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .clickable {
                        val c = Calendar.getInstance()
                        if (deadline > 0) c.timeInMillis = deadline
                        val dialog = DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                val picked = Calendar.getInstance()
                                picked.set(y, m, d)
                                deadline = BudgetState.endOfDay(picked.timeInMillis)
                            },
                            c.get(Calendar.YEAR),
                            c.get(Calendar.MONTH),
                            c.get(Calendar.DAY_OF_MONTH)
                        )
                        dialog.datePicker.minDate = System.currentTimeMillis() - 1000
                        dialog.show()
                    }
                    .padding(14.dp)
            ) {
                Text(
                    if (deadline == 0L) "Pick a date" else fmt.format(deadline),
                    color = if (deadline == 0L) TextWhiteSoft else TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (deadline != 0L) {
                TextButton(onClick = { deadline = 0L }) {
                    Text("Clear", color = ExpenseRed)
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        SvPrimaryButton(
            text = if (initial == null) "Create goal" else "Save changes",
            enabled = canSave
        ) { onSave(name.trim(), t, deadline) }
    }
}

@Composable
private fun MoneySheet(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    val amount = amountText.toDoubleOrNull() ?: 0.0

    SvSheet(title = title, subtitle = subtitle, onDismiss = onDismiss) {
        AmountField(value = amountText, onChange = { amountText = it }, tint = AccentText)

        Spacer(modifier = Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AMOUNT_IDEAS.forEach { idea ->
                SvChip(
                    text = rupeesRaw(idea),
                    selected = amount == idea,
                    tint = AccentPurple
                ) { amountText = idea.toLong().toString() }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        SvPrimaryButton(text = confirmLabel, enabled = amount > 0) { onConfirm(amount) }
    }
}

@Composable
private fun CatBudgetSheet(
    initialCat: String?,
    initialLimit: Double?,
    onDismiss: () -> Unit,
    onSave: (String, Double) -> Unit,
    onRemove: () -> Unit
) {
    val available = PAYMENT_CATEGORIES.filter {
        it != "Personal use" && !SavingsState.catBudgets.containsKey(it)
    }
    var cat by remember { mutableStateOf(initialCat ?: available.firstOrNull() ?: "Others") }
    var limit by remember { mutableStateOf(initialLimit?.toLong()?.toString() ?: "") }

    val v = limit.toDoubleOrNull() ?: 0.0
    val canSave = v > 0 && (initialCat != null || available.isNotEmpty())

    SvSheet(
        title = if (initialCat == null) "New category budget" else "Edit category budget",
        subtitle = "Set a monthly limit for one kind of spending",
        onDismiss = onDismiss
    ) {
        if (initialCat == null) {
            if (available.isEmpty()) {
                Text(
                    "Every category already has a budget.",
                    color = TextWhiteSoft,
                    fontSize = 14.sp
                )
            } else {
                Text(
                    "Category",
                    color = TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    available.forEach { c ->
                        CatPick(cat = c, isSelected = cat == c) { cat = c }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(categoryTint(cat).copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    CategoryIcon(cat, 22)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    cat,
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        AmountField(value = limit, onChange = { limit = it }, tint = AccentText)

        Spacer(modifier = Modifier.height(22.dp))

        SvPrimaryButton(text = "Save budget", enabled = canSave) { onSave(cat, v) }

        if (initialCat != null) {
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onRemove,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Remove this budget", color = ExpenseRed, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// ---------------- popup when a category limit is crossed ----------------

@Composable
fun CategoryBudgetWatcher(transactions: List<ExpenseTransaction>) {
    val levels = remember { mutableMapOf<String, Int>() }
    var alert by remember { mutableStateOf<Pair<String, String>?>(null) }

    val snapshot = SavingsState.catBudgets.map { (cat, limit) ->
        Triple(cat, limit, categorySpent(transactions, cat))
    }
    val key = snapshot.joinToString { "${it.first}:${it.second}:${it.third}" }

    LaunchedEffect(key) {
        snapshot.forEach { (cat, limit, spent) ->
            val level = when {
                limit <= 0 -> 0
                spent >= limit -> 2
                spent >= limit * 0.8 -> 1
                else -> 0
            }
            val previous = levels[cat]
            if (previous != null && level > previous) {
                alert = if (level == 2) {
                    "$cat budget exceeded" to
                            "You have spent ${rupees(spent)} of your ${rupees(limit)} limit for $cat."
                } else {
                    "$cat budget almost used" to
                            "You have used 80% of your ${rupees(limit)} limit for $cat."
                }
            }
            levels[cat] = level
        }
    }

    alert?.let { (title, message) ->
        val tone = if (title.contains("exceeded")) ExpenseRed else AmberTone

        Dialog(onDismissRequest = { alert = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(PanelColor)
                    .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .background(tone.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = tone,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    title,
                    color = TextWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    message,
                    color = TextWhiteSoft,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = { alert = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tone,
                        contentColor = Color.White
                    )
                ) {
                    Text("Got it", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}