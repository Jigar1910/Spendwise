package com.jigss.spendwise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jigss.spendwise.ui.theme.*

data class CategorySlice(
    val name: String,
    val amount: Double,
    val color: Color
)

// Words that tell the category. The first group that matches wins, so order matters.
private val categoryWords: List<Pair<String, List<String>>> = listOf(
    "Health" to listOf(
        "medicine", "medical", "medicines", "pharmacy", "chemist", "doctor", "hospital", "clinic",
        "health", "dentist", "dental", "tablet", "tablets", "syrup", "injection", "checkup",
        "blood test", "xray", "gym", "yoga", "protein", "apollo", "pharmeasy", "netmeds", "1mg",
        "dawai", "dawa", "davai", "dava", "ilaj"
    ),
    "Entertainment" to listOf(
        "movie", "movies", "cinema", "pvr", "inox", "bookmyshow", "netflix", "hotstar", "spotify",
        "youtube", "amazon prime", "prime video", "sonyliv", "zee5", "entertainment", "game", "games",
        "gaming", "concert", "party", "picnic", "film", "mela", "club", "bowling"
    ),
    "Grocery" to listOf(
        "grocery", "groceries", "kirana", "vegetable", "vegetables", "fruit", "fruits", "milk",
        "bread", "eggs", "egg", "rice", "atta", "flour", "sugar", "dal", "oil", "ghee", "paneer",
        "curd", "butter", "sabzi", "sabji", "doodh", "dahi", "chawal", "cheeni", "namak", "ration",
        "rashan", "anda", "aata", "phal", "blinkit", "zepto", "bigbasket", "instamart", "dmart",
        "jiomart", "supermarket", "soap", "shampoo", "detergent"
    ),
    "Transport" to listOf(
        "transport", "transportation", "petrol", "diesel", "fuel", "cng", "uber", "ola", "rapido",
        "taxi", "cab", "auto", "rickshaw", "bus", "metro", "train", "irctc", "flight", "indigo",
        "redbus", "parking", "toll", "fastag", "bike service", "car service", "scooty", "kiraya bus",
        "travel", "e-rickshaw"
    ),
    "Food & Dining" to listOf(
        "food", "dining", "zomato", "swiggy", "restaurant", "cafe", "coffee", "tea", "chai", "chaa",
        "lunch", "dinner", "breakfast", "snack", "snacks", "pizza", "burger", "momos", "momo",
        "noodles", "maggi", "pasta", "sandwich", "biryani", "samosa", "dosa", "idli", "thali",
        "paratha", "chole", "bhature", "pani puri", "golgappa", "golgappe", "chaat", "rolls", "shake",
        "milkshake", "juice", "lassi", "cold drink", "coke", "pepsi", "ice cream", "icecream", "cake",
        "pastry", "chocolate", "chips", "biscuit", "sweets", "mithai", "khana", "nashta", "dhaba",
        "canteen", "tiffin", "mess", "dominos", "mcdonald", "mcdonalds", "kfc", "starbucks", "subway",
        "haldiram", "bakery"
    ),
    "Shopping" to listOf(
        "shopping", "shop", "amazon", "flipkart", "myntra", "meesho", "ajio", "nykaa", "clothes",
        "cloth", "shirt", "tshirt", "jeans", "dress", "kurti", "kurta", "suit", "saree", "shoes",
        "sandals", "slippers", "bag", "purse", "watch", "jewellery", "earrings", "makeup", "lipstick",
        "perfume", "mobile cover", "charger", "earphones", "headphones", "laptop", "furniture", "gift",
        "book", "books", "notebook", "stationery", "pen", "kapde", "kapda", "joote", "jute", "chappal",
        "zudio", "croma", "decathlon", "mall"
    ),
    "Bills" to listOf(
        "bill", "bills", "electricity", "bijli", "water bill", "recharge", "wifi", "internet",
        "broadband", "rent", "kiraya", "emi", "loan", "insurance", "gas", "cylinder", "dth", "cable",
        "airtel", "jio", "vodafone", "bsnl", "tata play", "postpaid", "fees", "fee", "tuition",
        "subscription", "maintenance", "tax"
    )
)

// "Others" when no word is recognised
fun categoryOf(title: String): String {
    val lower = title.lowercase()
    val words = lower.split(Regex("[^\\p{L}\\p{M}0-9]+")).filter { it.isNotEmpty() }

    return categoryWords.firstOrNull { (_, keys) ->
        keys.any { key ->
            if (' ' in key || '-' in key) key in lower
            else words.any { w ->
                // Long names also match with extra letters, like "swiggyupi"
                w == key || (key.length >= 6 && w.startsWith(key))
            }
        }
    }?.first ?: "Others"
}

private fun amountOf(text: String): Double =
    text.replace("₹", "").replace(",", "").trim().toDoubleOrNull() ?: 0.0

// Colours of the chosen theme, grey for Others
private val ChartPalette: List<Color>
    get() = ThemeState.palette.chart
private val OthersGrey = Color(0xFF94A3B8)

private fun buildSlices(transactions: List<ExpenseTransaction>): List<CategorySlice> {
    val raw = transactions
        .filter { !it.isIncome }
        .groupBy { categoryFor(it) }
        .map { (name, items) -> CategorySlice(name, items.sumOf { amountOf(it.amount) }, OthersGrey) }
        .filter { it.amount > 0 }
        .sortedByDescending { it.amount }

    val top = raw.take(4).toMutableList()
    val restSum = raw.drop(4).sumOf { it.amount }

    if (restSum > 0) {
        val idx = top.indexOfFirst { it.name == "Others" }
        if (idx >= 0) {
            top[idx] = top[idx].copy(amount = top[idx].amount + restSum)
        } else {
            top.add(CategorySlice("Others", restSum, OthersGrey))
        }
    }

    val named = top.filter { it.name != "Others" }
    val others = top.filter { it.name == "Others" }

    return named.mapIndexed { i, s -> s.copy(color = ChartPalette[i % ChartPalette.size]) } +
            others.map { it.copy(color = OthersGrey) }
}

@Composable
fun ExpenseBreakdownSection(
    transactions: List<ExpenseTransaction>,
    budget: Double = 20000.0
) {
    // Same dates as the budget. If the budget is not running today, use this month.
    val now = System.currentTimeMillis()
    val budgetRunning = now in BudgetState.startMillis..BudgetState.endMillis
    val range =
        if (budgetRunning) BudgetState.startMillis to BudgetState.endMillis
        else BudgetState.monthRange()

    val slices = buildSlices(
        transactions.filter { t ->
            val ms = txMillis(t)
            ms != null && ms >= range.first && ms <= range.second
        }
    )
    val total = slices.sumOf { it.amount }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "Expense Breakdown",
                color = TextWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (budgetRunning) "This budget · ${BudgetState.label()}" else "This month",
                color = TextWhiteSoft,
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (slices.isEmpty()) {
                Text(
                    "No expenses yet. Tap + to add your first one.",
                    color = TextWhiteSoft,
                    fontSize = 14.sp
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DonutChart(
                        slices = slices,
                        total = total,
                        modifier = Modifier.size(150.dp)
                    )

                    Spacer(modifier = Modifier.width(18.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        slices.forEach { s ->
                            LegendRow(s, total)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DonutChart(
    slices: List<CategorySlice>,
    total: Double,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 20.dp.toPx()
            val gap = 3f
            var startAngle = -90f

            slices.forEach { s ->
                val sweep = (s.amount / total * 360.0).toFloat()
                drawArc(
                    color = s.color,
                    startAngle = startAngle + gap / 2,
                    sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                    useCenter = false,
                    topLeft = Offset(strokeWidth / 2, strokeWidth / 2),
                    size = Size(size.width - strokeWidth, size.height - strokeWidth),
                    style = Stroke(width = strokeWidth)
                )
                startAngle += sweep
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                rupees(total),
                color = TextWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1
            )
            Text("Spent", color = TextWhiteSoft, fontSize = 12.sp)
        }
    }
}

@Composable
fun LegendRow(s: CategorySlice, total: Double) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(s.color, CircleShape)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            s.name,
            color = TextWhite,
            fontSize = 14.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )

        Text(
            "${(s.amount / total * 100).toInt()}%",
            color = TextWhiteSoft,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// Shown inside the Budget sheet
@Composable
fun BudgetCard(spent: Double, budget: Double) {
    val progress = if (budget > 0) (spent / budget).toFloat().coerceIn(0f, 1f) else 0f
    val percent = if (budget > 0) (spent / budget * 100).toInt() else 0
    val daysLeft = BudgetState.daysLeft()
    val ended = System.currentTimeMillis() > BudgetState.endMillis

    val (message, tone) = when {
        spent > budget -> "Over by ${rupees(spent - budget)}" to ExpenseRed
        ended -> "Ended" to OthersGrey
        percent >= 80 -> "Close to your limit" to Color(0xFFF59E0B)
        else -> "You're on track" to IncomeGreen
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    BudgetState.label(),
                    color = TextWhiteSoft,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tone.copy(alpha = 0.15f))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    rupees(spent),
                    color = TextWhite,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    " of ${rupees(budget)}",
                    color = TextWhiteSoft,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 4.dp)
                )
                Text(
                    "$percent%",
                    color = tone,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Overlay.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .clip(RoundedCornerShape(50))
                        .background(tone)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                if (ended) "This budget has ended. Pick new dates below."
                else "${rupees((budget - spent).coerceAtLeast(0.0))} left · " +
                        (if (daysLeft == 1) "1 day to go" else "$daysLeft days to go"),
                color = TextWhiteSoft,
                fontSize = 13.sp
            )
        }
    }
}