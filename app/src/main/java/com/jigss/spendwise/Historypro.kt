package com.jigss.spendwise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val HxFilters = listOf("All", "Expenses", "Income")
private val HxPeriods = listOf("All time", "This month")

private fun hxSameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

private fun hxDayLabel(ms: Long?): String {
    if (ms == null) return "Earlier"
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    val now = Calendar.getInstance()
    if (hxSameDay(c, now)) return "Today"
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (hxSameDay(c, now)) return "Yesterday"
    return SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(ms))
}

private fun hxInThisMonth(ms: Long?): Boolean {
    if (ms == null) return false
    val c = Calendar.getInstance()
    c.timeInMillis = ms
    val now = Calendar.getInstance()
    return c.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            c.get(Calendar.MONTH) == now.get(Calendar.MONTH)
}

@Composable
fun HistoryScreenPro(
    transactions: List<ExpenseTransaction>,
    onOpen: (ExpenseTransaction) -> Unit,
    onDelete: (ExpenseTransaction) -> Unit,
    onSpendCash: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) } // 0 All, 1 Expenses, 2 Income
    var tab by remember { mutableStateOf(0) } // 0 Transactions, 1 Categories, 2 Cash
    var period by remember { mutableStateOf(0) } // for Categories: 0 All time, 1 This month
    var openCategory by remember { mutableStateOf<String?>(null) }
    var showTools by remember { mutableStateOf(true) } // search bar and filter chips

    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current

    // Scrolling down hides the search bar and chips, scrolling up brings them back
    val scrollWatcher = remember {
        object : NestedScrollConnection {
            private var moved = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                // Pulling down when the list is already at the top
                if (available.y > 0f) {
                    moved = 0f
                    showTools = true
                    return Offset.Zero
                }

                val dy = consumed.y
                if (dy == 0f) return Offset.Zero
                if ((dy > 0f) != (moved > 0f)) moved = 0f
                moved += dy

                if (moved < -40f && showTools) {
                    focusManager.clearFocus()
                    showTools = false
                } else if (moved > 40f && !showTools) {
                    showTools = true
                }
                return Offset.Zero
            }
        }
    }

    // A new search or filter starts from the top of the list
    LaunchedEffect(filter, query, tab, period) { listState.scrollToItem(0) }

    val all = transactions
        .reversed()
        .sortedByDescending { txMillis(it) ?: 0L }

    val q = query.trim().lowercase()
    val filtered = all.filter { t ->
        val cat = if (t.isIncome) "Income" else categoryFor(t)
        val typeOk = when (filter) {
            1 -> !t.isIncome
            2 -> t.isIncome
            else -> true
        }
        typeOk && (q.isEmpty() ||
                t.title.lowercase().contains(q) ||
                cat.lowercase().contains(q))
    }
    val groups = filtered.groupBy { hxDayLabel(txMillis(it)) }

    val monthTx = all.filter { hxInThisMonth(txMillis(it)) }
    val monthSpent = monthTx.filter { !it.isIncome }.sumOf { amountToDouble(it.amount) }
    val monthIncome = monthTx.filter { it.isIncome }.sumOf { amountToDouble(it.amount) }
    val monthName = remember {
        SimpleDateFormat("MMMM", Locale.getDefault()).format(Date())
    }

    // ---- Categories tab: every expense, grouped ----
    val categoryTx = all.filter { t ->
        !t.isIncome &&
                (period == 0 || hxInThisMonth(txMillis(t))) &&
                (q.isEmpty() || t.title.lowercase().contains(q) ||
                        categoryFor(t).lowercase().contains(q))
    }
    val categoryTotal = categoryTx.sumOf { amountToDouble(it.amount) }
    // Payments the app could not recognise stay on top, then the biggest category
    val categoryGroups = categoryTx
        .groupBy { categoryFor(it) }
        .toList()
        .sortedWith(
            compareByDescending<Pair<String, List<ExpenseTransaction>>> { it.first == "Others" }
                .thenByDescending { (_, list) -> list.sumOf { amountToDouble(it.amount) } }
        )

    // Tells which filter is on while the search bar is hidden
    val activeFilter = listOf(
        when {
            tab == 1 && period == 1 -> HxPeriods[1]
            tab == 0 && filter != 0 -> HxFilters[filter]
            else -> ""
        },
        if (q.isEmpty()) "" else "\"${query.trim()}\""
    ).filter { it.isNotEmpty() }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .statusBarsPadding()
            .padding(top = 28.dp)
    ) {
        // ---- Title, always visible ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "All spends",
                    color = TextWhite,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (tab == 2) "The cash you have, and where it went"
                    else if (!showTools && activeFilter.isNotEmpty()) "Showing $activeFilter"
                    else "All your transactions in one place",
                    color = TextWhiteSoft,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !showTools && tab != 2,
                enter = fadeIn(tween(220)) + scaleIn(tween(220)),
                exit = fadeOut(tween(160)) + scaleOut(tween(160))
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(GlassFill)
                        .border(1.dp, GlassBorder, CircleShape)
                        .clickable { showTools = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "Show search and filters",
                        tint = TextWhite,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        HxTabs(
            selected = tab,
            onSelect = {
                tab = it
                showTools = true
            }
        )

        // ---- Search and chips: slide up when scrolling down ----
        AnimatedVisibility(
            visible = showTools && tab != 2,
            enter = expandVertically(tween(280), expandFrom = Alignment.Bottom) +
                    slideInVertically(tween(280)) { -it / 3 } +
                    fadeIn(tween(280)),
            exit = shrinkVertically(tween(280), shrinkTowards = Alignment.Bottom) +
                    slideOutVertically(tween(280)) { -it / 3 } +
                    fadeOut(tween(200))
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search by name or category") },
                    leadingIcon = {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = TextWhiteSoft
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = TextWhiteSoft,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { query = "" }
                                    .padding(4.dp)
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        focusedBorderColor = AccentPurple,
                        unfocusedBorderColor = GlassBorder,
                        cursorColor = AccentPurple,
                        focusedContainerColor = GlassFill,
                        unfocusedContainerColor = GlassFill,
                        focusedPlaceholderColor = TextWhiteSoft,
                        unfocusedPlaceholderColor = TextWhiteSoft
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tab == 0) {
                        HxFilters.forEachIndexed { index, label ->
                            HxChip(label, filter == index) { filter = index }
                        }
                    } else {
                        HxPeriods.forEachIndexed { index, label ->
                            HxChip(label, period == index) { period = index }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (tab == 2) CashTab(
            transactions = transactions,
            onOpen = onOpen,
            onSpend = onSpendCash,
            modifier = Modifier.weight(1f)
        )
        else LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollWatcher),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 10.dp,
                bottom = 140.dp
            )
        ) {
            if (tab == 0) {
                item {
                    HxSummary(
                        title = "Spent in $monthName",
                        amount = rupees(monthSpent),
                        firstLabel = "Income",
                        firstValue = rupees(monthIncome),
                        secondLabel = "Transactions",
                        secondValue = monthTx.size.toString()
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                }

                if (filtered.isEmpty()) {
                    item {
                        HxEmpty(
                            title = if (all.isEmpty()) "No transactions yet" else "Nothing found",
                            message = if (all.isEmpty())
                                "Your payments will show up here as soon as you add them."
                            else
                                "Try a different name, or switch the filter above."
                        )
                    }
                }

                groups.forEach { (label, list) ->
                    item {
                        val daySpent = list.filter { !it.isIncome }
                            .sumOf { amountToDouble(it.amount) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                label.uppercase(),
                                color = TextWhiteSoft,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (daySpent > 0) {
                                Text(
                                    "Spent ${rupees(daySpent)}",
                                    color = TextWhiteSoft,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    items(list) { t ->
                        HxRow(t = t, onClick = { onOpen(t) })
                    }

                    item { Spacer(modifier = Modifier.height(10.dp)) }
                }
            } else {
                item {
                    HxSummary(
                        title = if (period == 1) "Spent in $monthName" else "Total spending",
                        amount = rupees(categoryTotal),
                        firstLabel = "Categories",
                        firstValue = categoryGroups.size.toString(),
                        secondLabel = "Payments",
                        secondValue = categoryTx.size.toString()
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (categoryGroups.isEmpty()) {
                    item {
                        HxEmpty(
                            title = if (q.isEmpty()) "No spending yet" else "Nothing found",
                            message = if (q.isEmpty())
                                "Your expenses will be grouped here by category."
                            else
                                "Try a different name or category."
                        )
                    }
                }

                items(categoryGroups, key = { it.first }) { (cat, list) ->
                    HxCategoryCard(
                        cat = cat,
                        list = list,
                        total = categoryTotal,
                        isOpen = openCategory == cat,
                        onToggle = { openCategory = if (openCategory == cat) null else cat },
                        onOpen = onOpen
                    )
                }
            }
        }
    }
}

// Transactions | Categories | Cash, with a sliding highlight
@Composable
private fun HxTabs(selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(16.dp)

    BoxWithConstraints(
        modifier = Modifier
            .padding(start = 20.dp, end = 20.dp, top = 12.dp)
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(GlassFill)
            .border(1.dp, GlassBorder, shape)
            .padding(4.dp)
    ) {
        val part = maxWidth / 3
        val slide by animateDpAsState(
            targetValue = part * selected,
            animationSpec = tween(260),
            label = "tabSlide"
        )

        Box(
            modifier = Modifier
                .offset(x = slide)
                .width(part)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(AccentPurple)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            listOf("Transactions", "Categories", "Cash").forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (selected == index) Color.White else TextWhiteSoft,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// One category. Tap it to see its payments underneath.
@Composable
private fun HxCategoryCard(
    cat: String,
    list: List<ExpenseTransaction>,
    total: Double,
    isOpen: Boolean,
    onToggle: () -> Unit,
    onOpen: (ExpenseTransaction) -> Unit
) {
    val tint = categoryTint(cat)
    val spent = list.sumOf { amountToDouble(it.amount) }
    val share = if (total > 0) (spent / total).toFloat().coerceIn(0f, 1f) else 0f
    val turn by animateFloatAsState(
        targetValue = if (isOpen) 180f else 0f,
        animationSpec = tween(260),
        label = "arrow"
    )

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(tween(280))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(tint.copy(alpha = 0.20f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        CategoryIcon(cat, 25)
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (cat == "Others") "Unknown / Others" else cat,
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            (if (list.size == 1) "1 payment" else "${list.size} payments") +
                                    " · ${(share * 100).toInt()}%",
                            color = TextWhiteSoft,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        rupees(spent),
                        color = TextWhite,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isOpen) "Close" else "Open",
                        tint = TextWhiteSoft,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { rotationZ = turn }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Overlay.copy(alpha = 0.10f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(share)
                            .clip(RoundedCornerShape(50))
                            .background(tint)
                    )
                }
            }

            if (isOpen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tint.copy(alpha = 0.07f))
                        .padding(vertical = 4.dp)
                ) {
                    if (cat == "Others") {
                        Text(
                            "Open a payment and tap Edit to give it a category.",
                            color = TextWhiteSoft,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    list.forEach { t ->
                        HxCategoryPayment(t = t, onClick = { onOpen(t) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HxCategoryPayment(t: ExpenseTransaction, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                t.title,
                color = TextWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                t.time.ifBlank { "Date not saved" },
                color = TextWhiteSoft,
                fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            maskIf("−${t.amount}"),
            color = TextWhite,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun HxChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) AccentPurple else GlassFill)
            .border(
                1.dp,
                if (selected) AccentPurple else GlassBorder,
                RoundedCornerShape(50)
            )
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 9.dp)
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
private fun HxSummary(
    title: String,
    amount: String,
    firstLabel: String,
    firstValue: String,
    secondLabel: String,
    secondValue: String
) {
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
                .size(140.dp)
                .background(Color.White.copy(alpha = 0.10f), CircleShape)
        )

        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                EyeToggle()
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                amount,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HxMini(firstLabel, firstValue)
                HxMini(secondLabel, secondValue)
            }
        }
    }
}

@Composable
private fun HxMini(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HxRow(t: ExpenseTransaction, onClick: () -> Unit) {
    val cat = if (t.isIncome) "Income" else categoryFor(t)
    val tint = categoryTint(cat)
    val clock = t.time.split(", ", limit = 2).getOrNull(1) ?: ""

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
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
                    .size(46.dp)
                    .background(tint.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CategoryIcon(cat, 24)
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    t.title,
                    color = TextWhite,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    if (t.cash) "$cat · Cash" else cat,
                    color = tint,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    maskIf(if (t.isIncome) "+${t.amount}" else "−${t.amount}"),
                    color = if (t.isIncome) IncomeGreen else TextWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                if (clock.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(clock, color = TextWhiteSoft, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun HxEmpty(title: String, message: String) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(AccentPurple.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.History,
                    contentDescription = null,
                    tint = AccentText,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                title,
                color = TextWhite,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                message,
                color = TextWhiteSoft,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}