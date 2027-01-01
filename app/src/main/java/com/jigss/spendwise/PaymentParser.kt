package com.jigss.spendwise

import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

// What was found inside one bank message
data class ParsedPayment(
    val ref: String,
    val amount: Double,
    val isIncome: Boolean,
    val payee: String,   // empty for money received
    val account: String, // last digits, empty when the message does not say
    val messageTime: Long?,
    val hasLink: Boolean = false,
    val clear: Boolean = true // false when the message does not name a bank and an account
)

enum class SenderCheck { BANK, UNSURE, FAKE }

// Reads payment messages from Indian banks.
// Bank of Baroda has its own exact rules, tested on real messages.
// Other banks go through a general reader that looks for the amount, the account
// and words like "debited" or "credited". OTPs, offers, dues and failed payments are ignored.
object PaymentParser {

    // Rs.50.00 Dr. from A/C XXXXXX1234 and Cr. to shop@ybl. Ref:000000000000. AvlBal:...
    private val debit = Regex(
        """Rs\.?\s*([\d,]+(?:\.\d{1,2})?)\s*Dr\.?\s*from\s*A/C\s*[Xx*]*(\d{3,6})\s*and\s*Cr\.?\s*to\s*(\S+?)\.?\s*Ref:?\s*(\d{6,})""",
        RegexOption.IGNORE_CASE
    )

    // Your account is credited with INR 100.00 on 2026-01-01 10:00:00 AM by UPI Ref No 000000000000
    private val credit = Regex(
        """account\s+is\s+credited\s+with\s+INR\s*([\d,]+(?:\.\d{1,2})?)\s+on\s+(\d{4}-\d{2}-\d{2}\s+\d{1,2}:\d{2}:\d{2}\s*[AP]M).*?UPI\s+Ref\s+No\.?\s*(\d{6,})""",
        RegexOption.IGNORE_CASE
    )

    // (2026:01:01 10:00:00), a 12-hour time without AM or PM
    private val debitTime =
        Regex("""\((\d{4}):(\d{2}):(\d{2})\s+(\d{1,2}):(\d{2}):(\d{2})\)""")

    private val link = Regex("""https?://|www\.|bit\.ly|tinyurl|wa\.me""", RegexOption.IGNORE_CASE)
    private val header = Regex("""^(?:[A-Z]{2}-)?([A-Z0-9]{3,10}(?:-[A-Z]{2})?)(-[A-Z])?$""")

    private val prefix = Regex("""^[A-Z]{2}-""")

    // Parts of the sender names that banks use
    private val bankCodes = listOf(
        "BOB", "SBI", "HDFC", "ICICI", "AXIS", "KOTAK", "PNB", "CANBNK", "CNRB", "UNION", "UBOI",
        "BOI", "MAHABK", "CENTBK", "CBOI", "INDBNK", "INDBK", "IOB", "UCO", "PSB", "IDFC", "INDUS",
        "YESB", "FED", "RBL", "AUBANK", "AUSFB", "BANDHN", "IDBI", "KARB", "KBL", "SIB",
        "DCB", "JKB", "PAYTMB", "IPB", "AIRBNK", "JIOPB", "SCB", "CITI", "HSBC", "DBS", "EQUTAS",
        "UJJIVN", "TMB", "CUB", "KVB", "NSDL", "DHAN", "KGB", "SARASW", "SRCB", "JUPITR", "FINO", "BDN", "MAHB", "CSB", "ESFB", "SURYOD", "UTKRSH", "BNK", "BANK"
    )
    private val phoneNumber = Regex("""^\+?[\d\s()-]{5,}$""")

    fun parse(message: String, now: Long = System.currentTimeMillis()): ParsedPayment? {
        // Some banks use fancy bold letters. This turns them into normal ones.
        val text = Normalizer.normalize(message, Normalizer.Form.NFKC)
            .replace(Regex("""\s+"""), " ").trim()
        return parseBob(text, now) ?: parseAnyBank(text)
    }

    private fun parseBob(text: String, now: Long): ParsedPayment? {
        // Real messages from Bank of Baroda always have these, and never a link
        if (!text.contains("AvlBal", ignoreCase = true)) return null
        if (!text.contains("BOB")) return null
        if (link.containsMatchIn(text)) return null

        debit.find(text)?.let { m ->
            val (amount, account, payee, ref) = m.destructured
            val value = amount.replace(",", "").toDoubleOrNull() ?: return null
            if (value <= 0) return null
            return ParsedPayment(ref, value, false, payee, account, readDebitTime(text, now))
        }

        credit.find(text)?.let { m ->
            val (amount, time, ref) = m.destructured
            val value = amount.replace(",", "").toDoubleOrNull() ?: return null
            if (value <= 0) return null
            val ms = try {
                SimpleDateFormat("yyyy-MM-dd hh:mm:ss a", Locale.ENGLISH)
                    .parse(time.replace(Regex("""\s+"""), " ").uppercase())?.time
            } catch (e: Exception) {
                null
            }
            return ParsedPayment(ref, value, true, "", "", ms)
        }

        return null
    }

    // ---------------- any other bank ----------------

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    // Nothing has moved yet, or the message is only an offer
    private val notAPayment = words(
        """\botp\d*\b|one.?time.?password|(?:will|to|shall)\s+be\s+(?:auto[\s-]*)?(?:debited|credited|deducted)""" +
                """|has\s+requested|requested\s+(?:money|rs|inr)|collect\s+request|declin|\bfail|unsuccessful|insufficient""" +
                """|could\s+not|pre-?approved|apply\s+now|\beligible\b|\bconvert\b|refund\s+initiated""" +
                """|mandate.{0,40}(?:created|registered|revoked|cancelled)|created.{0,20}mandate""" +
                """|credited\s+to\s+(?:the\s+)?beneficiary|mandate.{0,120}received|bill\s+of.{0,70}not\s+processed""" +
                """|received.{0,40}voucher|\basba\b|net\s+interest|no\s+salary"""
    )
    // Paying a credit card bill: the bank account sends its own message for this
    private val cardBill = words(
        """received.{0,90}credit\s+card|payment\s+of.{0,30}(?:received|credited).{0,60}card|payment.{0,40}received.{0,60}\bcard\b|received.{0,40}payment.{0,60}\bcard\b"""
    )
    private val due = words("""\bis\s+due\b|\bdue\s+(?:on|date|by)\b|overdue|outstanding""")
    private val moved = words("""\b(?:debited|credited|sent|deposited|withdrawn|spent)\b""")

    private const val NUMBER = """((?:\d[\d,]*(?:\.\d{1,3})?)|\.\d{1,2})"""
    private val money = words("""(?:\bRs\.?|\bINR|₹)\s*:?\s*(?:Rs\.?\s*)?$NUMBER""")
    // SBI writes "debited by 50.0" without Rs
    private val bareMoney = words("""\b(?:debited|credited)\s+(?:by|for|with)\s+$NUMBER""")
    private val balanceWord = words(
        """(?:\bbal|balance|limit|lmt|avl\w*\s*amt|up\s*to)\W*(?:(?:is|of|as)\W*)?$"""
    )
    private val accountNo =
        words("""(?:a/?c|acct|acc|account|card)[^\d]{0,22}?[Xx*.]*\d*?(\d{3,4})(?!\d)""")
    private val accountWord = words(
        """\b(?:a/?c|acct?|account|bank|indianbank|stanchart|hsbc|equitas\S*)\b|card\b|a/c|kotak|-(?:sbi|pnb|boi)\b"""
    )
    private val bankWord = words("""\bbank\b|bank\b""")

    private val outWord = words(
        """debited|\bdebit\b(?!\s*card)|\bspent\b|withdrawn|\bsent\b|\bpaid\b|transferred|deducted|\bused\b""" +
                """|\busing\b|\bpurchase|\bdr\b|\b(?:txn|transaction)\s+of\b|payment\s+(?:successful|of)\b|\btransaction\s+number\b"""
    )
    private val inWord = words(
        """credited|\bcredit\b(?!\s*(?:card|limit))|received|deposited|refunded|reversed|\bcr\b"""
    )
    // "Ravi has received Rs 60 from your A/c" is money going out
    private val leftMine = words("""received.{0,30}from\s+your\b""")
    // "Cashback has been sent to your A/c" is money coming in
    private val cameToMe = words("""\b(?:sent|transferred|paid)\s+to\s+your\b""")

    private val cashOut = words("""withdrawn|cash\s+wdl|nfs\*?cash|cam\*""")

    private val refNo = words(
        """(?:UPI/[A-Z0-9]{2,4}/|\b(?:UPI|IMPS|NEFT|RRN|Ref(?:erence)?)\s*(?:Ref)?\s*(?:No|Number|ID)?\W{0,3})(\d{6,})"""
    )
    private val upiId = Regex("""(?<![\w.])([\w.\-]{2,}@[A-Za-z]{2,})\b(?!\.\w)""")

    // Where a name ends
    private const val END =
        """(?=\s+(?:on|in|ref|refno|via|upi|dt|dated?|not|avl|avb|bal|call|if|from|using|at|for|thru|through|towards|value|refunded|was|is|has|rrn|info|total|dtd|\d{1,2}[-/]\w{2,3}[-/]\d{2,4})\b|\s*[;(/]|\s*\.\s|\s*\.?\s*$|\.(?:avl|bal|avb|not|ref|rrn|upi|to|total)|\s*,\s)"""
    private const val GAP = """(?:\s*:\s*|\s+)"""

    // "UPI/P2M/0000/ZOMATO", "IMPS/FDRL/0000/EPIFI"
    private val pathName =
        words("""(?:UPI|IMPS)/(?:P2[AM]|[A-Z]{2,4})/[A-Z]?\d+/\s*(.+?)(?=\s+(?:not|on|value|via)\b|/|\.|$)""")
    private val infoName = words(
        """\bInfo\W*(?:(?:ACH|NACH|BIL|VPS|VIN|IIN|INF)\*|NEFT-\w+-)?\s*([A-Za-z][^*./]{1,40}?)(?=\*|\.|\s+on\b|$)"""
    )
    private val paidTo = listOf(
        pathName,
        words("""@UPI_(.+?)\s+\d"""),
        words("""^(.{2,50}?)\s+has\s+received"""),
        words("""\bBal\s+Rs\.?\s*[\d.,]+\s+(.{2,40}?)\s+credited\b"""),
        words(""";\s*([^;]{2,40}?)\s+credited\b"""),
        words("""credited\s+to\s+(.{2,40}?)$END"""),
        words("""\b(?:trf|transfer|transferred)\s+to$GAP(.{2,40}?)$END"""),
        words("""\btowards\s+(.{2,40}?)$END"""),
        infoName,
        words("""\b(?:at|to)$GAP(.{2,40}?)$END"""),
        // Axis writes the shop on its own line after the time
        words("""\d{2}:\d{2}:\d{2}(?:\s+IST)?\s+([A-Za-z].{1,30}?)\s+(?:avl|not|sms)\b"""),
        words("""\bon\s+([A-Za-z][A-Za-z .&'*_-]{1,40}?)(?=\s+\d|\s+on\b|\.\s)"""),
        words("""\bfor\s+([A-Za-z].{2,40}?)$END"""),
        words("""\bby\s+([A-Za-z].{2,40}?)$END"""),
        words("""\bdebit\W*(?:Rs\.?|INR)\s*[\d.,]+\s+([A-Za-z].{2,40}?)\s+Bal\b""")
    )
    private val cameFrom = listOf(
        words("""linked\s+to\s+mobile\s+\S+?\s*[-–]\s*([A-Za-z].{1,40}?)$END"""),
        words("""account\s+\w+/([A-Za-z].{1,40}?)$END"""),
        pathName,
        words("""\b(?:transfer|trf)\s+from\s+(.{2,40}?)$END"""),
        words("""\bfrom$GAP(?:beneficiary\s+)?((?:(?:Mr|Mrs|Ms|Dr)\.?\s+)?.{2,40}?)$END"""),
        words("""ACH\s+Credit\s*:\s*(.{2,40}?)$END"""),
        infoName,
        words("""\btowards\s+(.{2,40}?)$END"""),
        words("""\bfor\s+(monthly\s+interest)"""),
        words("""\bby[.\s]+([A-Za-z].{1,40}?)(?:-CBoI|$END)""")
    )
    private val notAName = words(
        """a/?c\b|\b(?:acct?|account|your|bank|debit\s*card|credit\s*card|card|call|sms|report|dispute|manage|rs|inr|upi|neft\w*|imps|rtgs|mob bk|customer|vpa|linked|you|by|the|atm|details|payment|cash|id|unauthorized|beneficiary)\b|^block\s+(?:upi|a/?c)|\d{6,}|^\d|^ist$|^inf$|https?|₹|^(?:an|s\.?i\.?)\b"""
    )

    private fun parseAnyBank(text: String): ParsedPayment? {
        if (notAPayment.containsMatchIn(text) || cardBill.containsMatchIn(text)) return null
        if (due.containsMatchIn(text) && !moved.containsMatchIn(text)) return null
        if (!accountWord.containsMatchIn(text)) return null

        // Some messages say both, like "debited for Rs 240; ZOMATO credited". The first one is yours.
        val out = outWord.find(text)?.range?.first
        val into = inWord.find(text)?.range?.first
        val isIncome = when {
            leftMine.containsMatchIn(text) -> false
            cameToMe.containsMatchIn(text) -> true
            out == null && into == null -> return null
            out == null -> true
            into == null -> false
            else -> into < out
        }

        // The amount closest to that word, leaving out balances and limits
        val wordAt = (if (isIncome) into else out) ?: into ?: out ?: 0
        val amount = (money.findAll(text) + bareMoney.findAll(text))
            .filterNot { m ->
                val before = text.substring(maxOf(0, m.range.first - 18), m.range.first)
                balanceWord.containsMatchIn(before)
            }
            .mapNotNull { m ->
                m.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }
                    ?.let { it to abs(m.range.first - wordAt) }
            }
            .minByOrNull { it.second }?.first ?: return null

        val account = accountNo.find(text)?.groupValues?.get(1).orEmpty()
        val ref = refNo.find(text)?.groupValues?.get(1)
        val key = when {
            // Without a number, the message itself is the key
            ref == null -> "msg" + text.hashCode().toUInt().toString(16) + "-" + text.length
            // Sending money between your own banks gives both messages the same number
            isIncome -> "$ref-in"
            else -> ref
        }

        return ParsedPayment(
            ref = key,
            amount = amount,
            isIncome = isIncome,
            payee = findName(text, if (isIncome) cameFrom else paidTo).ifBlank {
                if (!isIncome && cashOut.containsMatchIn(text)) "Cash withdrawal" else ""
            },
            account = account,
            messageTime = null,
            hasLink = link.containsMatchIn(text),
            clear = account.isNotEmpty() && bankWord.containsMatchIn(text)
        )
    }

    private fun findName(text: String, patterns: List<Regex>): String {
        upiId.find(text)?.let { return it.groupValues[1] }
        return patterns.asSequence()
            .flatMap { it.findAll(text) }
            .map { it.groupValues[1].replace(Regex("""^VPA\s+""", RegexOption.IGNORE_CASE), "").trim(' ', '.', ',', '-', ':', '*') }
            .firstOrNull { it.length >= 2 && it.any(Char::isLetter) && !notAName.containsMatchIn(it) }
            .orEmpty()
    }

    // The bank does not say AM or PM, so take the later one that has already happened
    private fun readDebitTime(text: String, now: Long): Long? {
        val n = debitTime.find(text)?.groupValues?.drop(1)?.map { it.toInt() } ?: return null
        val c = Calendar.getInstance()
        c.clear()
        c.set(n[0], n[1] - 1, n[2], n[3], n[4], n[5])
        val morning = c.timeInMillis
        val evening = morning + 12 * 3_600_000L
        return if (n[3] < 12 && evening <= now) evening else morning
    }

    // Banks send from names like JK-BOBSMS-S. Ordinary phone numbers cannot use such a name.
    fun checkSender(sender: String): SenderCheck {
        val s = sender.trim()
        if (phoneNumber.matches(s)) return SenderCheck.FAKE
        val code = header.find(if (prefix.containsMatchIn(s)) s.uppercase() else s)?.groupValues?.get(1) ?: return SenderCheck.UNSURE
        return if (bankCodes.any { it in code }) SenderCheck.BANK else SenderCheck.UNSURE
    }

    // A readable name when the UPI ID makes it obvious
    fun niceName(payee: String): String {
        // Some banks already give a name, like "ZOMATO"
        if ('@' !in payee) {
            return payee.lowercase().split(" ")
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        val id = payee.substringBefore('@').lowercase()
        return when {
            id.startsWith("playstore") -> "Google Play"
            id.startsWith("zomato") -> "Zomato"
            id.startsWith("swiggy") -> "Swiggy"
            id.startsWith("amazon") -> "Amazon"
            id.startsWith("flipkart") -> "Flipkart"
            id.startsWith("blinkit") -> "Blinkit"
            id.startsWith("zepto") -> "Zepto"
            id.startsWith("uber") -> "Uber"
            id.startsWith("rapido") -> "Rapido"
            id.startsWith("irctc") -> "IRCTC"
            id.startsWith("netflix") -> "Netflix"
            id.startsWith("spotify") -> "Spotify"
            else -> ""
        }
    }
}