package com.jigss.spendwise

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong

private const val EXAMPLE =
    "Main, Riya, Aman aur Neha trip par gaye. Maine hotel ke 4000 diye, Aman ne petrol ke 1200, " +
            "Riya ne dinner ke 800. Neha ne dinner nahi khaya."

private fun shown(name: String): String = if (name == ME) "You" else name

private suspend fun myName(context: Context): String =
    context.dataStore.data.first()[USER_NAME_KEY].orEmpty()

private fun shareText(context: Context, text: String) {
    try {
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                "Send with"
            )
        )
    } catch (e: Exception) {
        Toast.makeText(context, "No app found to send this.", Toast.LENGTH_SHORT).show()
    }
}

private fun summaryText(s: Split, r: SplitResult, myName: String): String {
    fun n(x: String) = if (x == ME) myName else x
    val sb = StringBuilder("${s.title}\nTotal: ${paiseLabel(r.total)}\n\n")
    s.items.filter { !it.payback }.forEach {
        sb.append("${it.what}: ${paiseLabel(it.paise)}, paid by ${n(it.paidBy)}\n")
    }
    sb.append("\n")
    if (r.paybacks.isEmpty()) sb.append("All settled.")
    else r.paybacks.forEach { sb.append("${n(it.from)} pays ${n(it.to)} ${paiseLabel(it.paise)}\n") }
    return sb.toString().trim()
}

// ---------------- the Split page ----------------

@Composable
fun SplitScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var splits by remember { mutableStateOf<List<Split>>(emptyList()) }
    var openId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        SplitAi.prepare()
        splits = SplitStore.load(context)
        loaded = true
    }

    fun change(all: List<Split>) {
        splits = all
        scope.launch { SplitStore.save(context, all) }
    }

    val open = splits.firstOrNull { it.id == openId }
    BackHandler { if (open != null) openId = null else onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // Stops touches from reaching the page underneath
            .pointerInput(Unit) { }
            .themeBackground()
            .statusBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back") {
                if (open != null) openId = null else onBack()
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    open?.title ?: "Split",
                    color = TextWhite,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (open == null) "Tell the story, get the maths"
                    else "${open.people.size} people",
                    color = TextWhiteSoft,
                    fontSize = 13.sp
                )
            }
        }

        if (!loaded) return@Column

        if (open == null) {
            SplitHome(
                splits = splits,
                onNew = { s ->
                    change(listOf(s) + splits)
                    openId = s.id
                },
                onOpen = { openId = it.id }
            )
        } else {
            key(open.id) {
                SplitPage(
                    split = open,
                    onChange = { changed ->
                        change(splits.map { if (it.id == changed.id) changed else it })
                    },
                    onDelete = {
                        openId = null
                        change(splits.filter { it.id != open.id })
                    }
                )
            }
        }
    }
}

// ---------------- description box and older splits ----------------

@Composable
private fun SplitHome(
    splits: List<Split>,
    onNew: (Split) -> Unit,
    onOpen: (Split) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    var needsCode by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val busy = job != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    "What happened?",
                    color = TextWhite,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                DescribeField(text, { text = it }, !busy, EXAMPLE)
                if (problem.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(problem, color = ExpenseRed, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (needsCode) PhoneCode()
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        problem = ""
                        needsCode = false
                        job = scope.launch {
                            try {
                                when (val r = SplitAi.read(text, myName = myName(context))) {
                                    is SplitRead.Ok -> onNew(r.split)
                                    is SplitRead.Failed -> {
                                        problem = r.message
                                        needsCode = r.needsCode
                                    }
                                }
                            } finally {
                                job = null
                            }
                        }
                    },
                    enabled = !busy && text.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPurple,
                        contentColor = Color.White,
                        disabledContainerColor = AccentPurple.copy(alpha = 0.5f),
                        disabledContentColor = Color.White
                    )
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Reading…", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Make the split", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(
                    onClick = {
                        if (busy) job?.cancel()
                        else onNew(
                            Split(System.currentTimeMillis(), "New split", "", listOf(ME), emptyList())
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "Cancel" else "Fill it by hand", color = TextWhiteSoft)
                }
                PrivacyNote()
            }
        }

        if (splits.isNotEmpty()) {
            Spacer(modifier = Modifier.height(22.dp))
            Text("Your splits", color = TextWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))
            splits.forEach { s ->
                val r = remember(s) { calculate(s) }
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { onOpen(s) }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(AccentPurple.copy(alpha = 0.18f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = AccentText,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                s.title,
                                color = TextWhite,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${s.people.size} people · Total ${maskIf(paiseLabel(r.total))}",
                                color = TextWhiteSoft,
                                fontSize = 13.sp
                            )
                        }
                        if (r.total > 0) {
                            val mine = r.net[ME] ?: 0L
                            if (abs(mine) >= 100 || r.paybacks.isEmpty()) NetText(mine)
                            else Text("${r.paybacks.size} left", color = TextWhiteSoft, fontSize = 12.sp)
                        }
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = TextWhiteSoft
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(140.dp))
    }
}

// Shown one time, until the code is added in Firebase
@Composable
private fun PhoneCode() {
    val context = LocalContext.current
    var code by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // The code is made in the background the first time, so look a few times
        repeat(10) {
            code = withContext(Dispatchers.IO) { SplitAi.phoneCode(context) }
            if (code != null) return@LaunchedEffect
            delay(500)
        }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Overlay.copy(alpha = 0.08f))
            .padding(14.dp)
    ) {
        Text("Code of this phone", color = TextWhiteSoft, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            code ?: "Not ready yet. Close the app, open it and try again.",
            color = TextWhite,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        code?.let { c ->
            Spacer(modifier = Modifier.height(10.dp))
            Pill("Copy code", true) {
                val clip = ClipData.newPlainText("Spendwise", c)
                // The phone does not show the code in its copy message
                clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                Toast.makeText(context, "Copied. Keep it secret.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

// ---------------- one split ----------------

private val avatarColors: List<Color>
    get() = ThemeState.palette.tints

@Composable
private fun Avatar(name: String, people: List<String>, size: Int = 40) {
    val color = avatarColors[people.indexOf(name).coerceAtLeast(0) % avatarColors.size]
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(color.copy(alpha = 0.20f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            shown(name).take(1).uppercase(),
            color = color,
            fontSize = (size * 0.4f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun payback(from: String, to: String, paise: Long) = SplitItem(
    id = System.currentTimeMillis(),
    what = "Paid back",
    paidBy = from,
    paise = paise,
    people = listOf(to),
    payback = true
)

@Composable
private fun SplitPage(
    split: Split,
    onChange: (Split) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tap = rememberTap()
    val strongTap = rememberTap(strong = true)
    val result = remember(split) { calculate(split) }
    var tab by remember { mutableStateOf(if (split.items.isEmpty()) 1 else 0) }
    var editing by remember { mutableStateOf<SplitItem?>(null) }
    var person by remember { mutableStateOf<String?>(null) }
    var giving by remember { mutableStateOf(false) }
    var addByText by remember { mutableStateOf(false) }
    var addPerson by remember { mutableStateOf(false) }
    var joined by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSpend by remember { mutableStateOf(false) }
    val myShare = result.share[ME] ?: 0L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        HeroCard(
            result = result,
            onShare = {
                scope.launch {
                    val me = context.dataStore.data.first()[USER_NAME_KEY].orEmpty()
                    shareText(context, summaryText(split, result, me.ifBlank { "Me" }))
                }
            },
            menu = { close ->
                if (myShare > 0) {
                    val done = split.spendId != 0L && split.spendPaise == myShare
                    MenuLine(
                        when {
                            done -> "My share is in Spends"
                            split.spendId != 0L -> "Update my share in Spends"
                            else -> "Add my share to Spends"
                        },
                        enabled = !done
                    ) { close(); confirmSpend = true }
                }
                MenuLine("Rename") { close(); rename = true }
                MenuLine("Delete split", color = ExpenseRed) { close(); confirmDelete = true }
            }
        )

        if (split.unclear.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFF59E0B).copy(alpha = 0.14f))
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    split.unclear,
                    color = TextWhite,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 12.dp)
                )
                IconButton(onClick = { onChange(split.copy(unclear = "")) }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Hide", tint = TextWhiteSoft)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Tabs(listOf("Settle up", "Expenses", "People"), tab) {
            tap()
            tab = it
        }
        Spacer(modifier = Modifier.height(14.dp))

        when (tab) {
            0 -> SettleTab(
                split = split,
                result = result,
                onPaid = {
                    strongTap()
                    onChange(split.copy(items = split.items + payback(it.from, it.to, it.paise)))
                },
                onRemind = {
                    shareText(
                        context,
                        "Hi ${it.from}! For ${split.title}, please send me ${paiseLabel(it.paise)}. Thank you!"
                    )
                },
                onCollector = { onChange(split.copy(collector = it)) },
                onGive = { giving = true },
                onOpen = { editing = it }
            )

            1 -> ExpensesTab(
                split = split,
                onOpen = { editing = it },
                onByText = { addByText = true },
                onByHand = {
                    if (split.people.size < 2) addPerson = true
                    else editing = SplitItem(0L, "", ME, 0L, emptyList())
                }
            )

            else -> PeopleTab(
                split = split,
                result = result,
                onOpen = { person = it },
                onAdd = { addPerson = true }
            )
        }
        Spacer(modifier = Modifier.height(140.dp))
    }

    // ---------------- sheets and dialogs ----------------

    editing?.let { item ->
        val save: (SplitItem) -> Unit = { changed ->
            onChange(
                split.copy(
                    items = if (item.id == 0L) {
                        split.items + changed.copy(id = System.currentTimeMillis())
                    } else {
                        split.items.map { if (it.id == item.id) changed else it }
                    }
                )
            )
            editing = null
        }
        val remove = {
            onChange(split.copy(items = split.items.filter { it.id != item.id }))
            editing = null
        }
        if (item.payback) {
            GiveSheet(item, split.people, onDismiss = { editing = null }, onDelete = remove, onSave = save)
        } else {
            ItemSheet(
                item, split.people,
                onDismiss = { editing = null },
                onDelete = if (item.id == 0L) null else remove,
                onSave = save
            )
        }
    }

    if (giving) {
        GiveSheet(
            item = null,
            people = split.people,
            onDismiss = { giving = false },
            onDelete = null
        ) {
            onChange(split.copy(items = split.items + it))
            giving = false
        }
    }

    if (addByText) {
        AddByTextSheet(
            split = split,
            onDismiss = { addByText = false }
        ) { more ->
            // Ids are made from the time, so they are never the same as older ones
            val someoneNew = more.people.any { it !in split.people }
            onChange(
                split.copy(
                    people = (split.people + more.people).distinct(),
                    // A friend who joins later does not share the older expenses
                    items = (if (someoneNew) onlyFor(split.items, split.people) else split.items) + more.items,
                    unclear = more.unclear
                )
            )
            addByText = false
        }
    }

    person?.let { name ->
        PersonSheet(
            name = name,
            split = split,
            result = result,
            onDismiss = { person = null },
            onSend = { shareText(context, it) },
            onRename = { new ->
                onChange(renamed(split, name, new))
                person = null
            },
            onRemove = {
                onChange(
                    split.copy(
                        people = split.people - name,
                        collector = if (split.collector == name) "" else split.collector
                    )
                )
                person = null
            }
        )
    }

    if (addPerson) {
        NameDialog(
            title = "Add a person",
            label = "First name",
            start = "",
            check = { nameProblem(it, split.people) },
            onDismiss = { addPerson = false }
        ) {
            onChange(split.copy(people = split.people + it))
            addPerson = false
            tab = 2
            if (split.items.any { i -> forEveryone(i) }) joined = it
        }
    }

    joined?.let { name ->
        SplitDialog(onDismiss = { joined = null }) {
            DialogTitle("Does $name share the older expenses?")
            SoftText("Choose No if $name joined later. You can change each expense any time.")
            DialogButtons(
                yes = "Yes",
                color = AccentPurple,
                no = "No, joined later",
                onNo = {
                    onChange(split.copy(items = onlyFor(split.items, split.people - name)))
                    joined = null
                },
                onYes = { joined = null }
            )
        }
    }

    if (rename) {
        NameDialog(
            title = "Rename",
            label = "Name of this split",
            start = split.title,
            check = { null },
            onDismiss = { rename = false }
        ) {
            onChange(split.copy(title = it))
            rename = false
        }
    }

    if (confirmDelete) {
        SplitDialog(onDismiss = { confirmDelete = false }) {
            DialogTitle("Delete this split?")
            SoftText("The list and who owes what will be gone. Your share in Spends stays, if you added it.")
            DialogButtons("Delete", ExpenseRed, onNo = { confirmDelete = false }, onYes = onDelete)
        }
    }

    if (confirmSpend) {
        SplitDialog(onDismiss = { confirmSpend = false }) {
            DialogTitle("${paiseLabel(myShare)} is your share")
            SoftText("It counts in your budget as one expense. If you already said Yes to payments of this split, delete them in Spends, or they count twice.")
            DialogButtons(
                "Add it",
                AccentPurple,
                onNo = { confirmSpend = false },
                onYes = {
                    confirmSpend = false
                    strongTap()
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val id = if (split.spendId != 0L) split.spendId else TransactionStore.newId()
                        try {
                            TransactionStore.saveFromAlert(
                                context,
                                ExpenseTransaction(
                                    title = "${split.title}, my share",
                                    amount = paiseLabel(myShare),
                                    isUserAdded = true,
                                    time = timeLabel(now),
                                    message = "Added from Split.",
                                    id = id,
                                    dateMillis = now
                                )
                            )
                            onChange(split.copy(spendId = id, spendPaise = myShare))
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not save it.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }
    }
}

private fun forEveryone(i: SplitItem) =
    !i.payback && i.mode == ShareMode.EQUAL && i.people.isEmpty()

// "Everyone" becomes these names, so a new person is not added to older expenses
private fun onlyFor(items: List<SplitItem>, people: List<String>): List<SplitItem> =
    items.map { if (forEveryone(it)) it.copy(people = people) else it }

private fun nameProblem(name: String, people: List<String>): String? = when {
    people.any { it.equals(name, ignoreCase = true) } -> "This name is already in the list."
    name.equals("You", ignoreCase = true) -> "You are already in the list."
    else -> null
}

private fun renamed(s: Split, old: String, new: String): Split {
    fun n(x: String) = if (x == old) new else x
    return s.copy(
        people = s.people.map { n(it) },
        collector = n(s.collector),
        items = s.items.map { i ->
            i.copy(
                paidBy = n(i.paidBy),
                people = i.people.map { n(it) },
                values = i.values.mapKeys { n(it.key) }
            )
        }
    )
}

// ---------------- the card on top ----------------

@Composable
private fun HeroCard(
    result: SplitResult,
    onShare: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val toGet = result.paybacks.filter { it.to == ME }.sumOf { it.paise }
    val toPay = result.paybacks.filter { it.from == ME }.sumOf { it.paise }
    val left = toGet - toPay

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(BalanceStart, BalanceEnd)))
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        result.total == 0L -> "No expenses yet"
                        left > 0 -> "You get back"
                        left < 0 -> "You have to pay"
                        result.paybacks.isEmpty() -> "Everyone is settled"
                        else -> "You are settled"
                    },
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                if (result.total > 0) {
                    IconButton(onClick = onShare) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = "Share with the group",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Box {
                    IconButton(onClick = { open = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = Color.White)
                    }
                    DropdownMenu(
                        expanded = open,
                        onDismissRequest = { open = false },
                        containerColor = PanelColor
                    ) { menu({ open = false }) }
                }
            }
            Text(
                maskIf(paiseLabel(abs(left))),
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold
            )
            if (result.total > 0) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    HeroNumber("Total", result.total, Modifier.weight(1f))
                    HeroNumber("Your share", result.share[ME] ?: 0L, Modifier.weight(1f))
                    HeroNumber("You paid", result.paid[ME] ?: 0L, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HeroNumber(label: String, paise: Long, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        Text(
            maskIf(rupeesRaw(paise / 100.0)),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun MenuLine(
    text: String,
    color: Color = TextWhite,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(text, color = if (enabled) color else TextWhiteSoft, fontSize = 14.sp) },
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
private fun Tabs(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Overlay.copy(alpha = 0.08f))
            .padding(4.dp)
    ) {
        names.forEachIndexed { i, name ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (i == selected) AccentPurple else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    name,
                    color = if (i == selected) Color.White else TextWhiteSoft,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ---------------- Settle up ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettleTab(
    split: Split,
    result: SplitResult,
    onPaid: (Payback) -> Unit,
    onRemind: (Payback) -> Unit,
    onCollector: (String) -> Unit,
    onGive: () -> Unit,
    onOpen: (SplitItem) -> Unit
) {
    var choosing by remember { mutableStateOf(false) }
    val given = split.items.filter { it.payback }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (result.paybacks.isEmpty()) {
                Row(
                    modifier = Modifier.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (result.total > 0) IncomeGreen else TextWhiteSoft
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        if (result.total > 0) "Nobody owes anything" else "Add an expense first",
                        color = TextWhite,
                        fontSize = 15.sp
                    )
                }
            }
            result.paybacks.forEachIndexed { i, p ->
                if (i > 0) Line()
                Row(
                    modifier = Modifier.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(p.from, split.people)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (p.from == ME) "You pay ${p.to}"
                            else "${p.from} pays ${if (p.to == ME) "you" else p.to}",
                            color = TextWhite,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            maskIf(paiseLabel(p.paise)),
                            color = when (ME) {
                                p.to -> IncomeGreen
                                p.from -> ExpenseRed
                                else -> TextWhite
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (p.to == ME) {
                        IconButton(onClick = { onRemind(p) }) {
                            Icon(
                                Icons.Rounded.Notifications,
                                contentDescription = "Remind ${p.from}",
                                tint = TextWhiteSoft
                            )
                        }
                    }
                    Pill("Paid", true) { onPaid(p) }
                }
            }
        }
    }

    // How the money goes around. Useful only when it can go in more than one way.
    if (split.people.size > 2 && result.total > 0) {
        Spacer(modifier = Modifier.height(12.dp))
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { choosing = !choosing }
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("How to settle", color = TextWhiteSoft, fontSize = 12.sp)
                        Text(
                            if (split.collector.isEmpty()) "Fewest payments"
                            else "Everything through ${if (split.collector == ME) "you" else split.collector}",
                            color = TextWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(if (choosing) "Close" else "Change", color = AccentText, fontSize = 13.sp)
                }
                if (choosing) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Pill("Fewest payments", split.collector.isEmpty()) { onCollector("") }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Or one person collects and pays", color = TextWhiteSoft, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    PeoplePills(split.people, { it == split.collector }) { onCollector(it) }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            given.forEach { g ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen(g) }
                        .heightIn(min = 46.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = IncomeGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        "${shown(g.paidBy)} gave ${g.people.joinToString { if (it == ME) "you" else it }}",
                        color = TextWhite,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        maskIf(paiseLabel(g.paise)),
                        color = TextWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (given.isNotEmpty()) Line()
            AddLine("Someone gave money to someone", onGive)
        }
    }
    if (result.paybacks.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "Amounts here are in whole rupees.",
            color = TextWhiteSoft,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ---------------- Expenses ----------------

private fun sharedBy(item: SplitItem, people: List<String>): String {
    if (item.mode != ShareMode.EQUAL) {
        val n = item.values.count { it.key in people && it.value > 0 }
        return if (item.mode == ShareMode.PARTS) "by parts, $n people" else "own amounts, $n people"
    }
    val out = people.filter { it !in item.people }
    return when {
        item.people.isEmpty() || out.isEmpty() -> "everyone"
        out.size <= 2 && item.people.size > 2 ->
            "all but ${out.joinToString(" and ") { if (it == ME) "you" else it }}"
        else -> item.people.joinToString { shown(it) }
    }
}

@Composable
private fun ExpensesTab(
    split: Split,
    onOpen: (SplitItem) -> Unit,
    onByText: () -> Unit,
    onByHand: () -> Unit
) {
    val expenses = split.items.filter { !it.payback }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ActionButton("Describe", Icons.Rounded.AutoAwesome, true, Modifier.weight(1f), onClick = onByText)
        ActionButton("Add by hand", Icons.Rounded.Add, false, Modifier.weight(1f), onClick = onByHand)
    }
    if (expenses.isEmpty()) return

    Spacer(modifier = Modifier.height(12.dp))
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            expenses.forEachIndexed { i, item ->
                if (i > 0) Line()
                val cat = categoryOf(item.what)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen(item) }
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(categoryTint(cat).copy(alpha = 0.18f), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) { CategoryIcon(cat, 21) }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item.what,
                            color = TextWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${shown(item.paidBy)} paid · ${sharedBy(item, split.people)}",
                            color = TextWhiteSoft,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        maskIf(paiseLabel(item.paise)),
                        color = TextWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// ---------------- People ----------------

@Composable
private fun PeopleTab(
    split: Split,
    result: SplitResult,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            split.people.forEach { name ->
                val net = result.net[name] ?: 0L
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen(name) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(name, split.people)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            shown(name),
                            color = TextWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "Share ${maskIf(rupeesRaw((result.share[name] ?: 0L) / 100.0))} · " +
                                    "paid ${maskIf(rupeesRaw((result.paid[name] ?: 0L) / 100.0))}",
                            color = TextWhiteSoft,
                            fontSize = 12.sp
                        )
                    }
                    NetText(net)
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = TextWhiteSoft
                    )
                }
            }
            Line()
            AddLine("Add a person", onAdd)
        }
    }
}

@Composable
private fun NetText(net: Long) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            when {
                abs(net) < 100 -> "Settled"
                net > 0 -> "gets"
                else -> "owes"
            },
            color = TextWhiteSoft,
            fontSize = 12.sp
        )
        if (abs(net) >= 100) {
            Text(
                maskIf(rupeesRaw(abs(net) / 100.0)),
                color = if (net > 0) IncomeGreen else ExpenseRed,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// Shows how the number of one person is made, so nobody has to argue
@Composable
private fun PersonSheet(
    name: String,
    split: Split,
    result: SplitResult,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit
) {
    var rename by remember { mutableStateOf(false) }
    val net = result.net[name] ?: 0L
    val shares = split.items.mapIndexedNotNull { i, item ->
        val part = if (item.payback) null else sharesOf(item, split.people, i)[name]
        if (part == null || part == 0L) null else item.what to part
    }
    val used = split.items.any {
        it.paidBy == name || name in it.people || (it.values[name] ?: 0L) > 0
    }
    val gave = result.gave[name] ?: 0L
    val got = result.got[name] ?: 0L
    val verdict = when {
        abs(net) < 100 -> "Settled"
        net > 0 -> "Gets ${rupeesRaw(net / 100.0)}"
        else -> "Owes ${rupeesRaw(-net / 100.0)}"
    }

    SplitSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, split.people, 48)
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(shown(name), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    maskIf(verdict),
                    color = when {
                        abs(net) < 100 -> TextWhiteSoft
                        net > 0 -> IncomeGreen
                        else -> ExpenseRed
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(modifier = Modifier.height(18.dp))

        shares.forEach { (what, part) -> SumLine(what, part) }
        if (shares.isNotEmpty()) Line()
        SumLine("Total share", result.share[name] ?: 0L, bold = true)
        SumLine("Paid for the group", result.paid[name] ?: 0L)
        if (gave > 0) SumLine("Gave to friends", gave)
        if (got > 0) SumLine("Got from friends", got)

        Spacer(modifier = Modifier.height(16.dp))
        if (name != ME) {
            ActionButton("Send this to $name", Icons.Rounded.Share, true, Modifier.fillMaxWidth()) {
                val sb = StringBuilder("${split.title}, $name\n\n")
                shares.forEach { (what, part) -> sb.append("$what: ${paiseLabel(part)}\n") }
                sb.append("\nYour share: ${paiseLabel(result.share[name] ?: 0L)}\n")
                sb.append("You paid: ${paiseLabel(result.paid[name] ?: 0L)}\n")
                if (gave > 0) sb.append("You gave: ${paiseLabel(gave)}\n")
                if (got > 0) sb.append("You got: ${paiseLabel(got)}\n")
                result.paybacks.filter { it.from == name || it.to == name }.forEach {
                    sb.append(
                        if (it.from == name) "\nPlease pay ${if (it.to == ME) "me" else it.to} ${paiseLabel(it.paise)}"
                        else "\n${if (it.from == ME) "I pay" else "${it.from} pays"} you ${paiseLabel(it.paise)}"
                    )
                }
                onSend(sb.toString().trim())
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { rename = true }) { Text("Correct name", color = TextWhiteSoft) }
                if (!used) {
                    TextButton(onClick = onRemove) { Text("Remove", color = ExpenseRed) }
                }
            }
        }
    }

    if (rename) {
        NameDialog(
            title = "Correct name",
            label = "First name",
            start = name,
            check = { if (it == name) null else nameProblem(it, split.people - name) },
            onDismiss = { rename = false },
            onSave = onRename
        )
    }
}

@Composable
private fun SumLine(label: String, paise: Long, bold: Boolean = false) {
    Row(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            label,
            color = if (bold) TextWhite else TextWhiteSoft,
            fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            maskIf(paiseLabel(paise)),
            color = TextWhite,
            fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium
        )
    }
}

// ---------------- one expense ----------------

private fun amountText(paise: Long): String = when {
    paise == 0L -> ""
    paise % 100 == 0L -> (paise / 100).toString()
    else -> "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"
}

private fun toPaise(text: String): Long = ((text.toDoubleOrNull() ?: 0.0) * 100).roundToLong()

private val amountShape = Regex("""^\d{0,8}(\.\d{0,2})?$""")

@Composable
private fun ItemSheet(
    item: SplitItem,
    people: List<String>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (SplitItem) -> Unit
) {
    var what by remember { mutableStateOf(item.what) }
    var amount by remember { mutableStateOf(amountText(item.paise)) }
    var paidBy by remember { mutableStateOf(item.paidBy) }
    var mode by remember { mutableStateOf(item.mode) }
    var sharers by remember { mutableStateOf(item.people.ifEmpty { people }.toSet()) }
    val parts = remember {
        mutableStateMapOf<String, Long>().apply {
            people.forEach {
                this[it] = if (item.mode == ShareMode.PARTS) item.values[it] ?: 0L else 1L
            }
        }
    }
    val amounts = remember {
        mutableStateMapOf<String, String>().apply {
            people.forEach {
                this[it] = if (item.mode == ShareMode.AMOUNTS) amountText(item.values[it] ?: 0L) else ""
            }
        }
    }
    val paise = toPaise(amount)
    val rest = paise - people.sumOf { toPaise(amounts[it].orEmpty()) }

    SplitSheet(onDismiss) {
        DialogTitle(if (item.id == 0L) "New expense" else "Edit expense")
        SplitField(what, { what = it.take(60) }, "What was it for?")
        Spacer(modifier = Modifier.height(10.dp))
        SplitField(amount, { if (amountShape.matches(it)) amount = it }, "Amount in ₹", KeyboardType.Decimal)

        Label("Who paid?")
        PeoplePills(people, { it == paidBy }) { paidBy = it }

        Label("How is it shared?")
        Tabs(listOf("Equally", "By parts", "Amounts"), mode.ordinal) { mode = ShareMode.entries[it] }
        Spacer(modifier = Modifier.height(12.dp))

        when (mode) {
            ShareMode.EQUAL -> {
                Text(
                    "Tap a name to leave them out.",
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                PeoplePills(people, { it in sharers }) {
                    sharers = if (it in sharers) sharers - it else sharers + it
                }
            }

            ShareMode.PARTS -> {
                Text(
                    "For example, days stayed or plates eaten.",
                    color = TextWhiteSoft,
                    fontSize = 12.sp
                )
                people.forEach { n ->
                    val now = parts[n] ?: 0L
                    Row(
                        modifier = Modifier.heightIn(min = 50.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(shown(n), color = TextWhite, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { parts[n] = (now - 1).coerceAtLeast(0) }) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Less for $n", tint = TextWhite)
                        }
                        Text(
                            now.toString(),
                            color = TextWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(30.dp)
                        )
                        IconButton(onClick = { parts[n] = (now + 1).coerceAtMost(99) }) {
                            Icon(Icons.Rounded.Add, contentDescription = "More for $n", tint = TextWhite)
                        }
                    }
                }
            }

            ShareMode.AMOUNTS -> {
                people.forEach { n ->
                    SplitField(
                        amounts[n].orEmpty(),
                        { if (amountShape.matches(it)) amounts[n] = it },
                        if (n == ME) "Your share in ₹" else "$n's share in ₹",
                        KeyboardType.Decimal
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        val problem = when {
            paise <= 0 -> "Write the amount."
            mode == ShareMode.EQUAL && sharers.isEmpty() -> "Choose at least one person."
            mode == ShareMode.PARTS && parts.values.all { it == 0L } -> "Give at least one part."
            mode == ShareMode.AMOUNTS && rest > 0 -> "${paiseLabel(rest)} is still left to divide."
            mode == ShareMode.AMOUNTS && rest < 0 -> "${paiseLabel(-rest)} too much."
            else -> ""
        }
        SaveArea(problem, onDelete) {
            onSave(
                item.copy(
                    what = what.trim().ifEmpty { "Expense" },
                    paidBy = paidBy,
                    paise = paise,
                    people = if (mode != ShareMode.EQUAL || sharers.containsAll(people)) emptyList()
                    else people.filter { it in sharers },
                    mode = mode,
                    values = when (mode) {
                        ShareMode.EQUAL -> emptyMap()
                        ShareMode.PARTS -> parts.toMap().filterValues { it > 0 }
                        ShareMode.AMOUNTS -> people.associateWith { toPaise(amounts[it].orEmpty()) }
                            .filterValues { it > 0 }
                    }
                )
            )
        }
    }
}

// ---------------- someone gave money to someone ----------------

@Composable
private fun GiveSheet(
    item: SplitItem?,
    people: List<String>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (SplitItem) -> Unit
) {
    var from by remember { mutableStateOf(item?.paidBy.orEmpty()) }
    var to by remember { mutableStateOf(item?.people?.firstOrNull().orEmpty()) }
    var amount by remember { mutableStateOf(amountText(item?.paise ?: 0L)) }
    val paise = toPaise(amount)

    SplitSheet(onDismiss) {
        DialogTitle("Money given")
        SoftText("Any friend to any friend, also an advance before the trip. The rest is worked out again.")

        Label("Who gave it?")
        PeoplePills(people, { it == from }) {
            from = it
            if (to == it) to = ""
        }
        Label("Who got it?")
        PeoplePills(people.filter { it != from }, { it == to }) { to = it }

        Spacer(modifier = Modifier.height(16.dp))
        SplitField(amount, { if (amountShape.matches(it)) amount = it }, "Amount in ₹", KeyboardType.Decimal)

        val problem = when {
            from.isEmpty() || to.isEmpty() -> "Choose both people."
            paise <= 0 -> "Write the amount."
            else -> ""
        }
        SaveArea(problem, onDelete) {
            onSave(payback(from, to, paise).let { if (item == null) it else it.copy(id = item.id) })
        }
    }
}

// ---------------- more expenses by text ----------------

@Composable
private fun AddByTextSheet(split: Split, onDismiss: () -> Unit, onAdd: (Split) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    var needsCode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    SplitSheet(onDismiss) {
        DialogTitle("What happened?")
        DescribeField(
            text, { text = it }, !busy,
            "Aman ne cab ke 600 diye. Riya ne lunch ke 1200, main nahi thi."
        )
        if (problem.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(problem, color = ExpenseRed, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (needsCode) PhoneCode()
        Spacer(modifier = Modifier.height(14.dp))
        ActionButton(
            if (busy) "Reading…" else "Add these",
            Icons.Rounded.AutoAwesome,
            true,
            Modifier.fillMaxWidth(),
            enabled = !busy && text.isNotBlank()
        ) {
            busy = true
            problem = ""
            needsCode = false
            scope.launch {
                try {
                    when (val r = SplitAi.read(text, split, myName(context))) {
                        is SplitRead.Ok -> onAdd(r.split)
                        is SplitRead.Failed -> {
                            problem = r.message
                            needsCode = r.needsCode
                        }
                    }
                } finally {
                    busy = false
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        PrivacyNote()
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    start: String,
    check: (String) -> String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(start) }
    val problem = check(name.trim())
    SplitDialog(onDismiss) {
        DialogTitle(title)
        SplitField(name, { name = it.take(30) }, label)
        if (problem != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(problem, color = ExpenseRed, fontSize = 13.sp)
        }
        DialogButtons(
            yes = "Save",
            color = AccentPurple,
            enabled = name.isNotBlank() && problem == null,
            onNo = onDismiss,
            onYes = { onSave(name.trim()) }
        )
    }
}

// ---------------- small pieces ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = PanelColor,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeoplePills(people: List<String>, on: (String) -> Boolean, onPick: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        people.forEach { n -> Pill(shown(n), on(n)) { onPick(n) } }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        color = TextWhiteSoft,
        fontSize = 13.sp,
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
    )
}

@Composable
private fun SoftText(text: String) {
    Text(text, color = TextWhiteSoft, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun Line() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Overlay.copy(alpha = 0.08f))
    )
}

@Composable
private fun SaveArea(problem: String, onDelete: (() -> Unit)?, onSave: () -> Unit) {
    Spacer(modifier = Modifier.height(18.dp))
    if (problem.isNotEmpty()) {
        Text(problem, color = TextWhiteSoft, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(8.dp))
    }
    ActionButton(
        "Save", null, true, Modifier.fillMaxWidth(), enabled = problem.isEmpty(), onClick = onSave
    )
    if (onDelete != null) {
        TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
            Text("Delete", color = ExpenseRed)
        }
    }
}

@Composable
private fun ActionButton(
    text: String,
    icon: ImageVector?,
    main: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (main) AccentPurple else Overlay.copy(alpha = 0.10f),
            contentColor = if (main) Color.White else TextWhite,
            disabledContainerColor = AccentPurple.copy(alpha = 0.4f),
            disabledContentColor = Color.White
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun DescribeField(
    text: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    example: String
) {
    OutlinedTextField(
        value = text,
        onValueChange = { if (it.length <= SplitAi.MAX_TEXT) onChange(it) },
        placeholder = { Text(example, color = TextWhiteSoft, fontSize = 14.sp) },
        enabled = enabled,
        minLines = 4,
        maxLines = 10,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextWhite,
            unfocusedTextColor = TextWhite,
            disabledTextColor = TextWhiteSoft,
            focusedBorderColor = AccentPurple,
            unfocusedBorderColor = GlassBorder,
            disabledBorderColor = GlassBorder,
            cursorColor = AccentPurple
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun PrivacyNote() {
    Text(
        "Sent to Google's AI, which may use it to improve Google products. First names only, please.",
        color = TextWhiteSoft,
        fontSize = 11.sp,
        lineHeight = 16.sp
    )
}


@Composable
private fun SplitDialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            content = content
        )
    }
}

@Composable
private fun DialogTitle(text: String) {
    Text(text, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(12.dp))
}

@Composable
private fun DialogButtons(
    yes: String,
    color: Color,
    enabled: Boolean = true,
    no: String = "Cancel",
    onNo: () -> Unit,
    onYes: () -> Unit
) {
    Spacer(modifier = Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onNo, modifier = Modifier.weight(1f)) {
            Text(no, color = TextWhiteSoft)
        }
        Button(
            onClick = onYes,
            enabled = enabled,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = color,
                contentColor = Color.White,
                disabledContainerColor = color.copy(alpha = 0.4f),
                disabledContentColor = Color.White
            )
        ) {
            Text(yes, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SplitField(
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
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) AccentPurple else Overlay.copy(alpha = 0.10f))
            .border(1.dp, if (on) AccentPurple else GlassBorder, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 15.dp, vertical = 9.dp)
    ) {
        Text(
            text,
            color = if (on) Color.White else TextWhite,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AddLine(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Rounded.Add,
            contentDescription = null,
            tint = AccentText,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text, color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.dp, GlassBorder, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = TextWhite, modifier = Modifier.size(20.dp))
    }
}