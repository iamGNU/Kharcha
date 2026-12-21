@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** "120+80" → 200. Null when there's nothing to add up. */
internal fun sum(expr: String): BigDecimal? {
    var total = BigDecimal.ZERO
    var any = false
    for (part in expr.split('+')) {
        if (part.isBlank()) continue
        total = total.add(Ledger.parse(part) ?: return null)
        any = true
    }
    return if (any) total else null
}

internal class Words(val amount: BigDecimal?, val note: String, val category: String?, val account: String?)

/** "120 chai" or "auto 60 cash": the number is the amount, an account name is the account, the rest finds the category. */
internal fun readWords(L: Ledger, text: String, type: String): Words {
    var amount: BigDecimal? = null
    var account: String? = null
    val rest = ArrayList<String>()
    for (w in text.trim().split(Regex("\\s+"))) {
        if (w.isEmpty()) continue
        val n = if (amount == null && w.firstOrNull()?.isDigit() == true) Ledger.parse(w.trimEnd(',', '.')) else null
        val a = if (account == null) L.accounts.firstOrNull { !it.closed && it.name.equals(w, true) }?.name else null
        when {
            n != null -> amount = n
            a != null -> account = a
            else -> rest.add(w)
        }
    }
    val note = rest.joinToString(" ")
    var category: String? = null
    if (note.isNotEmpty()) {
        val cats = L.categories(type)
        val low = note.lowercase(Locale.ROOT)
        category = cats.firstOrNull { it.equals(note, true) }
            ?: L.txs.filter { it.type == type && it.description.isNotEmpty() && it.description.lowercase(Locale.ROOT) == low }.maxByOrNull { it.date }?.category
            ?: cats.firstOrNull { c -> rest.any { it.length > 2 && c.lowercase(Locale.ROOT).startsWith(it.lowercase(Locale.ROOT)) } }
            ?: L.txs.filter { t -> t.type == type && rest.any { it.length > 2 && t.description.lowercase(Locale.ROOT).contains(it.lowercase(Locale.ROOT)) } }.maxByOrNull { it.date }?.category
    }
    return Words(amount, note, category, account)
}

private val STARTER = mapOf("expense" to listOf("Food", "Commute", "Groceries", "Travel", "Rent", "Bills", "Shopping", "Health", "Fun", "Lent"),
    "income" to listOf("Salary", "Freelance", "Interest", "Refund", "Gift", "Paid back"))

/**
 * Money lent or borrowed, picked like a category: "lend" (you lent someone money), "back" (they paid you back),
 * "borrow" (someone lent you money) or "repay" (you paid them back). Saved as a move to that person's account,
 * not as spending or income, so it's tracked until settled and then closes by itself.
 */
internal fun lendKind(type: String, category: String): String? {
    val c = category.trim().lowercase(Locale.ROOT)
    if (c.isEmpty()) return null
    val lend = c in setOf("lent", "lend", "lending", "udhaar", "udhar", "loan given") || c.startsWith("lent to")
    val back = c in setOf("paid back", "repaid", "repayment", "returned", "got back", "money back")
    val borrow = c in setOf("borrowed", "borrow", "loan taken")
    return when (type) {
        "expense" -> when { lend -> "lend"; back || borrow -> "repay"; else -> null }
        "income" -> when { lend || back -> "back"; borrow -> "borrow"; else -> null }
        else -> null
    }
}

/** The people behind lent and borrowed accounts ("Lent Ravi" is Ravi), with what's still owed either way. */
internal fun people(L: Ledger, kind: String): List<Triple<String, String, BigDecimal>> {
    val lent = kind == "lend" || kind == "back"
    val used = HashMap<String, String>()
    for (t in L.txs) { used.merge(t.account, t.date) { a, b -> maxOf(a, b) }; if (t.to.isNotEmpty()) used.merge(t.to, t.date) { a, b -> maxOf(a, b) } }
    return L.accounts.filter { a ->
        if (lent) a.type.equals("receivable", true) else a.type.equals("loan", true) && a.name.startsWith("Borrowed", true)
    }.filter { a -> when (kind) { "back" -> a.value.signum() > 0; "repay" -> a.value.signum() < 0; else -> true } }
        .sortedByDescending { used[it.name] ?: "" }
        .map { a -> Triple(personOf(a.name), a.name, a.value.abs()) }
}

internal fun personOf(account: String): String =
    account.replace(Regex("^(Lent|Borrowed)(\\s*-\\s*|\\s+to\\s+|\\s+from\\s+|\\s+)", RegexOption.IGNORE_CASE), "").trim().ifEmpty { account }

@Composable
internal fun AddSheet(m: Model, d: Draft, onClose: () -> Unit) {
    val L = m.L
    val edit = d.edit
    val item = d.item
    val fresh = edit == null && item == null && d.amount == null
    val prefs = Store.prefs(m.ctx)
    val kept = fresh && System.currentTimeMillis() - prefs.getLong("draft_at", 0) < 600_000
    val haptic = LocalHapticFeedback.current

    var type by remember { mutableStateOf(edit?.type ?: if (kept) prefs.getString("draft_type", "expense")!! else d.type.ifEmpty { "expense" }) }
    var expr by remember { mutableStateOf(edit?.let { Ledger.plain(it.amount) } ?: d.amount?.let { Ledger.plain(it) } ?: if (kept) prefs.getString("draft_expr", "")!! else "") }
    var note by remember { mutableStateOf(edit?.description ?: if (kept) prefs.getString("draft_note", "")!! else d.note) }
    var category by remember { mutableStateOf(edit?.category ?: item?.category ?: "") }
    val names = remember(L) { L.accountNames() }
    // day to day you pay from bank, cash, wallet or card: savings, pots, FDs and investments wait behind More
    val daily = remember(L) { spendingNames(L).ifEmpty { names } }
    val others = remember(L) { names.filter { it !in daily } }
    var account by remember { mutableStateOf(edit?.account ?: d.from.ifEmpty { daily.firstOrNull() ?: "" }) }
    var picked by remember { mutableStateOf(edit != null || d.from.isNotEmpty()) }       // you chose the account yourself
    var to by remember { mutableStateOf(edit?.to ?: d.to) }
    var date by remember { mutableStateOf(edit?.date ?: item?.date?.ifEmpty { null } ?: m.today()) }
    var error by remember { mutableStateOf("") }
    // The number pad shows unless you're typing a note. It doesn't rely on the note losing focus, which some phones
    // keep after the keyboard goes: Done, closing the keyboard, or a tap on the amount bring the pad back regardless.
    var noteFocused by remember { mutableStateOf(false) }
    var padWanted by remember { mutableStateOf(true) }
    val typing = noteFocused && !padWanted
    // an amount that was already there (changing an entry, or one filled in for you) shows selected:
    // the first number you type replaces it instead of going on the end
    var replace by remember { mutableStateOf(edit != null || d.amount != null) }
    var words by remember { mutableStateOf(false) }          // the amount came from what you typed in the note
    var all by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var split by remember { mutableStateOf(false) }
    var remember by remember { mutableStateOf(false) }
    val parts = remember { mutableStateListOf<Pair<String, BigDecimal>>() }
    var saved by remember { mutableStateOf(false) }
    var who by remember { mutableStateOf("") }             // lending: the person
    var newPerson by remember { mutableStateOf(false) }
    var tripsOpen by remember { mutableStateOf(false) }
    var tripsVer by remember { mutableStateOf(0) }
    // lending mode: a Lent or Paid back category. An old entry that already had it stays as it was unless you change it
    val lending = lendKind(type, category).takeIf { edit == null || !category.equals(edit.category, true) || type != edit.type }

    fun accountFor(cat: String): String? = L.txs.filter { it.type == type && it.category.equals(cat, true) }.maxByOrNull { it.date + it.seq }?.account
        ?.takeIf { names.contains(it) && (type == "transfer" || daily.contains(it)) }

    fun close() {
        if (fresh && !saved && (expr.isNotEmpty() || note.isNotEmpty())) prefs.edit().putString("draft_expr", expr).putString("draft_note", note)
            .putString("draft_type", type).putLong("draft_at", System.currentTimeMillis()).apply()
        else if (fresh) prefs.edit().remove("draft_at").apply()
        onClose()
    }

    /** Lent or borrowed: a move between your account and the person's, made (with their account) in one step. */
    fun lend(k: String, amt: BigDecimal) {
        val person = who.trim()
        val lentSide = k == "lend" || k == "back"
        val acct = people(L, if (lentSide) "lend" else "borrow").firstOrNull { it.first.equals(person, true) }?.second
            ?: ((if (lentSide) "Lent " else "Borrowed ") + person)
        val ops = ArrayList<Triple<String, org.json.JSONObject, String>>()
        if (L.account(acct) == null) ops.add(Triple("account_add", m.fields("name", acct, "type", if (lentSide) "receivable" else "loan", "opening", "0"), "New account $acct"))
        val out = k == "lend" || k == "repay"           // money leaves your account
        val desc = note.trim().ifEmpty { when (k) { "lend" -> "Lent to $person"; "back" -> "$person paid back"; "borrow" -> "Borrowed from $person"; else -> "Paid back $person" } }
        ops.add(Triple("add", m.fields("type", "transfer", "amount", Ledger.plain(amt), "account", if (out) account else acct, "to", if (out) acct else account,
            "category", if (lentSide) "Lent" else "Borrowed", "description", desc, "date", date), "$desc ${L.fmt(amt)}"))
        val before = L.account(acct)?.value ?: BigDecimal.ZERO
        val after = before + if (out) amt else amt.negate()        // above zero: they owe you; below: you owe them
        val said = when {
            after.signum() == 0 -> "$desc · ${L.fmt(amt)} · all settled"
            after.signum() > 0 -> "$desc · $person owes you ${L.fmt(after)}"
            else -> "$desc · you owe $person ${L.fmt(after.abs())}"
        }
        if (edit != null) { ops.add(0, Triple("delete", m.fields("id", edit.id), "Edit ${edit.title()}")) }
        if (edit != null && edit.pending()) { Store.removeOps(m.ctx, setOf(edit.opId)); ops.removeAt(0) }
        m.undoableOps(ops, said)
        close()
    }

    fun save(cat: String = category) {
        val amt = sum(expr)
        val transfer = type == "transfer"
        error = when {
            split && parts.isEmpty() -> "Type an amount, then tap its category."
            !split && (amt == null || amt.signum() <= 0) -> "Type the amount."
            account.isEmpty() -> if (transfer) "Pick where the money came from." else "Pick an account."
            transfer && to.isEmpty() -> "Pick where the money went."
            transfer && to.equals(account, true) -> "From and To are the same account."
            !transfer && !split && cat.isEmpty() -> "Pick a category."
            !transfer && !split && lendKind(type, cat) != null && (edit == null || !cat.equals(edit.category, true)) && who.isBlank() ->
                if (lendKind(type, cat) == "back") "Pick who paid you back." else "Pick who."
            else -> ""
        }
        if (error.isNotEmpty()) return
        saved = true
        if (m.buzz) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val k = if (!transfer && !split) lendKind(type, cat)?.takeIf { edit == null || !cat.equals(edit.category, true) || type != edit.type } else null
        if (k != null) { lend(k, amt!!); return }
        // "120 chai" typed in the note: the note keeps "chai", the 120 is the amount
        val typed = if (fresh && !split && amt != null) readWords(L, note, type).takeIf { it.amount != null && it.amount.compareTo(amt) == 0 } else null
        val desc = (typed?.note ?: note).trim()
        if (split) {
            m.undoableAll(parts.map { (c, a) -> m.fields("type", type, "amount", Ledger.plain(a), "account", account, "to", "",
                "category", L.matchCategory(c), "description", desc, "date", date) to desc.ifEmpty { c } },
                "Saved ${parts.size} entries · " + L.fmt(parts.fold(BigDecimal.ZERO) { x, y -> x + y.second }))
            close(); return
        }
        val c = if (transfer) "" else L.matchCategory(cat)
        val fl = m.fields("type", type, "amount", Ledger.plain(amt!!), "account", account, "to", if (transfer) to else "",
            "category", c, "description", desc, "date", date)
        val label = desc.ifEmpty { if (transfer) "Transfer" else c } + " " + L.fmt(amt)
        val said = L.fmt(amt) + " · " + if (transfer) "$account → $to" else "$c · $account"
        when {
            item != null -> { fl.put("id", item.id).put("action", "save").put("remember", remember); m.queue("review", fl, label); m.say("Saved $said") }
            edit != null -> m.undoableEdit(edit, fl, label, "Updated $said")
            else -> m.undoable("add", fl, label, "Saved $said")
        }
        close()
    }

    fun pickWho(n: String, owed: BigDecimal?) {
        who = n; error = ""
        val k = lending ?: return
        val amt = sum(expr)
        if (amt == null && owed != null && owed.signum() > 0 && (k == "back" || k == "repay")) { expr = Ledger.plain(owed); replace = true; return }
        if (amt != null && amt.signum() > 0 && account.isNotEmpty()) save()        // amount, then who: that's the whole entry
    }

    fun tapCategory(c: String) {
        val amt = sum(expr)
        if (split) {
            if (amt == null || amt.signum() <= 0) { error = "Type this part's amount first."; return }
            parts.add(c to amt); expr = ""; error = ""
            if (!picked && parts.size == 1) accountFor(c)?.let { account = it }
            return
        }
        category = c
        if (!picked) accountFor(c)?.let { account = it }
        if (lendKind(type, c) != null && who.isBlank()) { error = ""; return }       // next: who
        if (fresh && amt != null && amt.signum() > 0) save(c)        // amount, then category: that's the whole entry
        else error = ""
    }

    ModalBottomSheet(onDismissRequest = { close() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null) {
        // the sheet is its own window: its focus and keyboard are the ones to close, not the screen's behind it
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        fun doneTyping() { padWanted = true; keyboard?.hide(); focus.clearFocus(force = true) }
        val amt0 = sum(expr)
        val ready = when {
            split -> parts.isNotEmpty() && expr.isEmpty()
            type == "transfer" -> amt0 != null && amt0.signum() > 0 && account.isNotEmpty() && to.isNotEmpty() && !to.equals(account, true)
            else -> amt0 != null && amt0.signum() > 0 && account.isNotEmpty() && category.isNotEmpty() && (lending == null || who.isNotBlank())
        }
        fun finish() {        // the keyboard's Done key, or Save next to Done: save when the entry is complete, else just close the keyboard
            if (ready) { doneTyping(); save() } else doneTyping()
        }
        // the keyboard came up for the note: hide the pad. It went away (Back, or its own hide key): bring the pad back
        val ime = WindowInsets.isImeVisible
        LaunchedEffect(ime) {
            if (ime && noteFocused) padWanted = false
            else if (!ime && !padWanted) doneTyping()
        }
        val noteTaps = remember { MutableInteractionSource() }
        LaunchedEffect(noteTaps) {          // a tap on the note types again, even if it kept its focus
            noteTaps.interactions.collect { if (it is PressInteraction.Release) { padWanted = false; keyboard?.show() } }
        }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            // ---- what kind
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item == null) SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    listOf("expense" to "Spent", "income" to "Received", "transfer" to "Moved").forEachIndexed { i, (k, label) ->
                        SegmentedButton(type == k, { if (type != k) { type = k; category = ""; who = ""; split = false; parts.clear(); error = "" } },
                            SegmentedButtonDefaults.itemShape(i, 3), icon = {}) { Text(label) }
                    }
                } else Text("Bank SMS", Modifier.weight(1f).padding(start = 4.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                if (edit != null) IconButton(onClick = { m.delete(edit); onClose() }) { Icon(Icons.Rounded.DeleteOutline, "Delete this entry", tint = X.muted) }
                IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, "Close", tint = X.muted) }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (item != null) Surface(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = X.soft, shape = MaterialTheme.shapes.small) {
                    Muted(item.body, Modifier.padding(12.dp), 13)
                }
                // ---- amount
                val amt = sum(expr)
                val total = if (split) parts.fold(BigDecimal.ZERO) { x, y -> x + y.second } else null
                // the whole amount area, not just its digits: a tap there while you're typing a note brings the number pad back
                Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Type the amount") { if (typing) doneTyping() }.padding(top = 10.dp, bottom = 6.dp)
                    .heightIn(min = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(L.currency + (if (expr.isEmpty()) "0" else expr.replace("+", " + ")), fontSize = 40.sp, fontWeight = FontWeight.Light, maxLines = 1,
                        color = if (expr.isEmpty()) X.muted else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(MaterialTheme.shapes.small)
                            .background(if (replace && expr.isNotEmpty() && !typing) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(horizontal = 12.dp)
                            .semantics { contentDescription = "Amount " + (amt?.let { L.fmt(it) } ?: "empty") })
                    if (typing) Muted("Tap here for the number pad", size = 12)
                    if (expr.contains('+') && amt != null) Muted("= " + L.fmt(amt))
                    if (split) Muted(if (parts.isEmpty()) "Type a part's amount, tap its category. Repeat, then Save."
                        else parts.joinToString(" + ") { it.first + " " + L.fmt(it.second) } + " = " + L.fmt(total!!), Modifier.padding(horizontal = 20.dp), 13)
                }
                // ---- note, which also reads "120 chai"
                OutlinedTextField(note, { v ->
                    note = v
                    if (fresh && (expr.isEmpty() || words) && type != "transfer") {
                        val w = readWords(L, v, type)
                        if (w.amount != null) { expr = Ledger.plain(w.amount); words = true } else if (words) { expr = ""; words = false }
                        if (words) { w.category?.let { category = it }; (w.account ?: w.category?.let { accountFor(it) })?.let { account = it } }
                    }
                }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .onFocusChanged { noteFocused = it.isFocused; if (it.isFocused) padWanted = false },
                    interactionSource = noteTaps,
                    placeholder = { Text(if (fresh) "Note, or type it all: 120 chai" else "Note") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finish() }),
                    shape = MaterialTheme.shapes.medium)

                if (type == "transfer") {
                    Picker("From", names, account) { account = it; picked = true }
                    Picker("To", names, to) { to = it }
                } else {
                    // ---- trips: the rides you take together, added with one tap
                    val trips = remember(tripsVer) { Trips.all(m.ctx) }
                    val canTrip = remember(L) { rideDays(L).isNotEmpty() }
                    if (type == "expense" && fresh && expr.isEmpty() && note.isEmpty() && !split && (trips.isNotEmpty() || canTrip)) {
                        Muted("Trips", Modifier.padding(start = 20.dp, top = 4.dp), 13)
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (tr in trips) AssistChip(onClick = {
                                saved = true
                                if (m.buzz) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                m.undoableAll(tr.legs.map { l ->
                                    val acct = l.account.takeIf { a -> L.account(a)?.closed == false } ?: daily.firstOrNull() ?: ""
                                    m.fields("type", "expense", "amount", Ledger.plain(l.amount), "account", acct, "to", "",
                                        "category", L.matchCategory(l.category), "description", l.note, "date", date) to l.note.ifEmpty { l.category }
                                }, "Saved ${tr.name} · ${L.fmt(tr.total)}" + if (tr.legs.size > 1) " (${tr.legs.size} rides)" else "")
                                close()
                            }, label = { Text("${tr.name} · ${L.fmt(tr.total)}") }, leadingIcon = { Icon(Icons.Rounded.Commute, null, Modifier.size(18.dp)) })
                            AssistChip(onClick = { tripsOpen = true }, label = { Text(if (trips.isEmpty()) "Make a trip" else "Trips") },
                                leadingIcon = { Icon(if (trips.isEmpty()) Icons.Rounded.Add else Icons.Rounded.Edit, null, Modifier.size(18.dp)) })
                        }
                    }
                    // ---- one tap for what you add again and again
                    val again = remember(L, type) { repeats(L, type) }
                    if (fresh && expr.isEmpty() && note.isEmpty() && again.isNotEmpty()) {
                        Muted("Again", Modifier.padding(start = 20.dp, top = 4.dp), 13)
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (t in again) AssistChip(onClick = {
                                expr = Ledger.plain(t.amount); note = t.description; account = t.account; picked = true; save(t.category)
                            }, label = { Text(t.title() + " · " + L.fmt(t.amount)) }, leadingIcon = { Icon(categoryIcon(t.category), null, Modifier.size(18.dp)) })
                        }
                    }
                    // ---- categories
                    val cats = remember(L, type) {
                        val all = (L.categories(type) + (STARTER[type] ?: emptyList())).distinctBy { it.lowercase(Locale.ROOT) }
                        // the trip to work is an everyday entry: Commute always has a tile in the first rows
                        val i = all.indexOfFirst { it.equals("Commute", true) }
                        if (type == "expense" && i > 2) all.filterIndexed { j, _ -> j != i }.toMutableList().apply { add(2, all[i]) } else all
                    }
                    val shown = (if (all) cats else cats.take(7)).let { if (category.isNotEmpty() && it.none { c -> c.equals(category, true) }) listOf(category) + it else it }
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), maxItemsInEachRow = 4) {
                        for (c in shown) CatCell(c, categoryIcon(c), category.equals(c, true)) { tapCategory(c) }
                        CatCell(if (all) "New" else "More", if (all) Icons.Rounded.Add else Icons.Rounded.MoreHoriz, false) { if (all) naming = true else all = true }
                        repeat((4 - (shown.size + 1) % 4) % 4) { Spacer(Modifier.weight(1f)) }
                    }
                    // ---- lent or borrowed: to or from whom
                    if (lending != null) {
                        val list = people(L, lending)
                        Muted(when (lending) { "lend" -> "Lent to"; "back" -> "Paid back by"; "borrow" -> "Borrowed from"; else -> "Paid back to" },
                            Modifier.padding(start = 20.dp, top = 4.dp), 13)
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (who.isNotBlank() && list.none { it.first.equals(who, true) }) FilterChip(true, {}, { Text(who) })
                            for ((n, _, owed) in list) FilterChip(who.equals(n, true), { pickWho(n, owed) },
                                { Text(if ((lending == "back" || lending == "repay") && owed.signum() > 0) "$n · ${L.fmt(owed)}" else n) })
                            AssistChip(onClick = { newPerson = true }, label = { Text(if (list.isEmpty() && who.isBlank()) "Who?" else "Someone else") },
                                leadingIcon = { Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp)) })
                        }
                        Muted(when (lending) {
                            "lend" -> "Kharcha keeps track of what they owe you, and closes it once they pay you back."
                            "back" -> if (list.isEmpty()) "Nobody owes you anything in Kharcha. Pick Someone else to add who paid you." else "What they still owe goes down by this amount."
                            "borrow" -> "Kharcha keeps track of what you owe, and closes it once you pay it back."
                            else -> if (list.isEmpty()) "You don't owe anyone in Kharcha." else "What you owe goes down by this amount."
                        }, Modifier.padding(horizontal = 20.dp, vertical = 2.dp), 12)
                    }
                    Picker(if (type == "income") "Into" else "From", if (account.isNotEmpty() && !daily.contains(account)) listOf(account) + daily else daily, account,
                        more = others) { account = it; picked = true }
                }
                // ---- when, and extras
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val today = m.today()
                    val yest = LocalDate.now().minusDays(1).toString()
                    FilterChip(date == today, { date = today }, { Text("Today") })
                    FilterChip(date == yest, { date = yest }, { Text("Yesterday") })
                    FilterChip(date != today && date != yest, { pickDate = true }, { Text(if (date != today && date != yest) dayLabel(date) else "Other day") },
                        leadingIcon = { Icon(Icons.Rounded.CalendarToday, null, Modifier.size(16.dp)) })
                    if (fresh && type == "expense") FilterChip(split, { split = !split; parts.clear(); error = "" }, { Text("Split") },
                        leadingIcon = { Icon(Icons.Rounded.CallSplit, null, Modifier.size(16.dp)) })
                }
                if (item != null && item.last4.isNotEmpty() && !L.knownLast4.contains(item.last4)) Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Always use this account for ··${item.last4}", Modifier.weight(1f), fontSize = 14.sp)
                    Switch(remember, { remember = it })
                }
                if (error.isNotEmpty()) Text(error, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            }
            // ---- the number pad (the phone's keyboard takes over while you type a note)
            if (!typing) Pad(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).navigationBarsPadding(), saveLabel = if (edit != null) "Update" else "Save",
                onKey = { k ->
                    if (m.buzz) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    words = false; error = ""
                    if (replace && (k == "." || k.all { it.isDigit() })) expr = ""      // a new amount replaces the one shown selected
                    replace = false
                    expr = when (k) {
                        "⌫" -> expr.dropLast(1)
                        "+" -> if (expr.isEmpty() || expr.endsWith("+")) expr else "$expr+"
                        "." -> if (expr.substringAfterLast('+').contains('.')) expr else expr + (if (expr.isEmpty() || expr.endsWith("+")) "0." else ".")
                        else -> if (expr.substringAfterLast('+').length >= 10) expr else expr + k
                    }
                }, onSave = { save() })
            else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically) {
                if (ready) {
                    TextButton(onClick = { doneTyping() }) { Text("Done") }
                    Button(onClick = { finish() }) {
                        Text(when { edit != null -> "Update"; type == "transfer" || split -> "Save"; lending != null -> "Save · ${who.trim()}"; else -> "Save · ${L.matchCategory(category)}" })
                    }
                } else Button(onClick = { doneTyping() }) { Text("Done") }
            }
        }
    }
    if (naming) NameDialog("New category", "Category name", onClose = { naming = false }) { category = it; naming = false; tapCategory(it) }
    if (newPerson) NameDialog(if (lending == "back" || lending == "borrow") "Who was it?" else "Who?", "Their name", onClose = { newPerson = false }) {
        newPerson = false; pickWho(it.trim(), null)
    }
    if (tripsOpen) TripSheet(m) { tripsOpen = false; tripsVer++ }
    if (pickDate) {
        val st = rememberDatePickerState(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
            TextButton(onClick = { st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }; pickDate = false }) { Text("OK") }
        }) { DatePicker(st) }
    }
}

/** What you've added at least twice lately with the same name, amount and account. */
internal fun repeats(L: Ledger, type: String): List<Ledger.Tx> {
    val since = LocalDate.now().minusDays(60).toString()
    return L.txs.filter { it.type == type && it.date >= since }
        .groupBy { it.title().lowercase(Locale.ROOT) + "|" + it.category + "|" + it.amount.stripTrailingZeros() + "|" + it.account }
        .filter { it.value.size >= 2 }.values.sortedWith(compareByDescending<List<Ledger.Tx>> { it.size }.thenByDescending { g -> g.maxOf { it.date } })
        .take(5).map { g -> g.maxByOrNull { it.date }!! }.filter { t -> L.accounts.any { !it.closed && it.name == t.account } }
}

@Composable
private fun RowScope.CatCell(name: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.weight(1f).padding(4.dp).clip(MaterialTheme.shapes.medium)
        .background(if (on) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(icon, 44.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(name, Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
    }
}

/** A labelled row of choices that scrolls sideways. */
@Composable
internal fun Picker(label: String, options: List<String>, value: String, more: List<String> = emptyList(), onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Muted(label, Modifier.width(44.dp), 13)
        val first = remember { value }          // what's already chosen leads the row, so it's never off-screen
        val ordered = if (first.isNotEmpty() && options.any { it.equals(first, true) }) listOf(options.first { it.equals(first, true) }) + options.filter { !it.equals(first, true) } else options
        val extra = more.filter { o -> ordered.none { it.equals(o, true) } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (o in ordered) FilterChip(o.equals(value, true), { onPick(o) }, { Text(o) })
            // the accounts you rarely spend from (savings, pots, FDs) stay one tap away instead of side by side with the bank
            if (extra.isNotEmpty()) {
                if (open) for (o in extra) FilterChip(o.equals(value, true), { onPick(o) }, { Text(o) })
                else FilterChip(false, { open = true }, { Text("More") }, leadingIcon = { Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(16.dp)) })
            }
        }
    }
}

@Composable
internal fun Pad(modifier: Modifier = Modifier, saveLabel: String = "Save", onKey: (String) -> Unit, onSave: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in listOf(listOf("1", "2", "3", "⌫"), listOf("4", "5", "6", "+"), listOf("7", "8", "9", "."))) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in row) Key(k, Modifier.weight(1f)) { onKey(k) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("0", Modifier.weight(1f)) { onKey("0") }
            Key("00", Modifier.weight(1f)) { onKey("0"); onKey("0") }
            Button(onClick = onSave, Modifier.weight(2f).height(52.dp), shape = MaterialTheme.shapes.medium) { Text(saveLabel, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun Key(k: String, modifier: Modifier, onClick: () -> Unit) {
    val soft = k == "⌫" || k == "+" || k == "."
    Box(modifier.height(52.dp).clip(MaterialTheme.shapes.medium).background(if (soft) MaterialTheme.colorScheme.surfaceVariant else X.soft.copy(alpha = 0.6f))
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = when (k) { "⌫" -> "Delete"; "+" -> "Plus"; "." -> "Point"; else -> k } },
        contentAlignment = Alignment.Center) {
        if (k == "⌫") Icon(Icons.Rounded.Backspace, null, Modifier.size(22.dp)) else Text(k, fontSize = 22.sp)
    }
}

@Composable
internal fun NameDialog(title: String, hint: String, initial: String = "", onClose: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, placeholder = { Text(hint) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)) },
        confirmButton = { TextButton(onClick = { if (v.isNotBlank()) onOk(v.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}
