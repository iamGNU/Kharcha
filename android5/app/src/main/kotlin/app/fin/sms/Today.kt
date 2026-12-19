@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

@Composable
internal fun Today(m: Model, onProfile: () -> Unit) {
    val L = m.L
    val p = m.plan
    var breakdown by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    val prefs = Store.prefs(m.ctx)
    // after an update: what changed since the version you last saw (not the whole history)
    val news = remember { val seen = prefs.getString("seen_version", "") ?: ""; if (seen == VERSION) emptyList() else changesSince(seen) }
    var fresh by remember { mutableStateOf(news.isNotEmpty() && L.loaded && L.txs.isNotEmpty()) }
    LaunchedEffect(Unit) {
        if (L.txs.isEmpty()) prefs.edit().putString("seen_version", VERSION).apply()
        if (Store.phoneOnly(m.ctx) && Vault.on(m.ctx) && System.currentTimeMillis() - Vault.last(m.ctx) > Vault.WEEK) Thread { Vault.backup(m.ctx) }.start()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Today", m.status(), onSub = if (Store.paired(m.ctx)) ({ m.say("Looking for your laptop…"); m.syncNow(true) }) else null) {
            IconButton(onClick = { m.hide = !m.hide; Store.prefs(m.ctx).edit().putBoolean("hide", m.hide).apply() }) {
                Icon(if (m.hide) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (m.hide) "Show amounts" else "Hide amounts", tint = X.muted)
            }
            IconButton(onClick = onProfile) { Icon(Icons.Rounded.Person, "Settings", tint = X.muted) }
        }
        if (!L.loaded) {
            Muted("Your finances will show up here after the first sync with your laptop. Be on home Wi-Fi with fin.py serve running.",
                Modifier.padding(20.dp), 15)
            return@Column
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (Sample.on(m)) Surface(color = X.soft, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Sample data, to look around with", Modifier.weight(1f), fontSize = 14.sp)
                    TextButton(onClick = { Sample.leave(m) }) { Text("Start for real") }
                }
            }
            Hero(m, p) { breakdown = true }
            DoNext(m, p) { review = true }
        }
        val today = m.today()
        val mine = L.txs.filter { it.date == today }.sortedByDescending { it.seq }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Muted("Added today", Modifier.weight(1f), 13)
            TextButton(onClick = { m.tab = 1 }) { Text("See all") }
        }
        if (mine.isEmpty()) Muted("Nothing yet. Tap + when you spend.", Modifier.padding(horizontal = 20.dp), 15)
        for (t in mine) TxRow(m, t) { m.draft = Draft(edit = t) }
    }
    if (breakdown && p != null) Breakdown(m, p) { breakdown = false }
    if (review) Review(m) { review = false }
    if (p != null && !fresh) Milestones(m, p)          // one thing at a time: a milestone waits for the update note
    if (fresh) {
        val gotIt = { fresh = false; prefs.edit().putString("seen_version", VERSION).apply() }
        Sheet(if (news.size == 1) "What's new in ${news[0].first}" else "What's new", gotIt) {
            Changes(news)
            Button(onClick = gotIt, Modifier.fillMaxWidth().padding(top = 8.dp).height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Got it") }
        }
    }
}

/** A short celebration at real moments: a month's saving done, a step finished, a goal reached. Each shows once. */
@Composable
private fun Milestones(m: Model, p: Plan) {
    val prefs = Store.prefs(m.ctx)
    val reached = ArrayList<Pair<String, String>>()
    if (p.step("starter")?.status == "done") reached.add("starter" to "Your starter emergency fund is full. A surprise bill no longer means debt.")
    if (p.step("full")?.status == "done") reached.add("full" to "Your full emergency fund is in place: ${p.months} months of costs, set aside.")
    if (p.step("debt")?.status == "done" && p.cards.isNotEmpty()) reached.add("debt" to "No card debt carried. That's the best return there is.")
    if (!p.expected && p.target.signum() > 0 && p.left.signum() == 0) reached.add("month:${p.month}" to "You paid yourself first this month: ${m.L.fmt(p.setAside)} set aside before spending.")
    for (g in p.goals) if (g.status == "done") reached.add("goal:${g.goal.name}" to "Goal reached: ${g.goal.name}.")
    val seen = prefs.getStringSet("milestones", emptySet())!!
    if (!prefs.getBoolean("milestones_init", false)) {          // what was already true before this version isn't news
        prefs.edit().putStringSet("milestones", seen + reached.map { it.first }).putBoolean("milestones_init", true).apply()
        return
    }
    var tick by remember { mutableStateOf(0) }
    tick
    val next = reached.firstOrNull { !seen.contains(it.first) } ?: return
    val grow = remember(next.first) { androidx.compose.animation.core.Animatable(0.3f) }
    LaunchedEffect(next.first) { grow.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 300f)) }
    AlertDialog(onDismissRequest = { prefs.edit().putStringSet("milestones", seen + next.first).apply(); tick++ },
        icon = { Box(Modifier.size((64 * grow.value).dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.EmojiEvents, null, Modifier.fillMaxSize(), tint = X.warn) } },
        title = { Text("Well done") }, text = { Text(next.second, fontSize = 16.sp, lineHeight = 23.sp) },
        confirmButton = { TextButton(onClick = { prefs.edit().putStringSet("milestones", seen + next.first).apply(); tick++ }) { Text("Nice") } })
}

/** The one number: what's left to spend today. */
@Composable
private fun Hero(m: Model, p: Plan?, onOpen: () -> Unit) {
    val L = m.L
    val spentToday = m.spentOn(m.today())
    val base = if (p == null) BigDecimal.ZERO else if (p.expected) p.income else p.got
    Card2(onClick = if (p != null && base.signum() > 0) onOpen else null) {
        if (p == null || base.signum() <= 0) {
            Muted("Spent today", size = 14)
            Text(m.fmt(rememberCount(spentToday)), fontSize = 44.sp, fontWeight = FontWeight.Light)
            Muted("Add your income (tap +, then Received) and Kharcha shows what's safe to spend each day.", Modifier.padding(top = 6.dp))
            return@Card2
        }
        val days = maxOf(p.daysLeft, 1)
        val share = p.safe.add(spentToday).divide(BigDecimal.valueOf(days.toLong()), 0, RoundingMode.HALF_UP).max(BigDecimal.ZERO)
        val left = share.subtract(spentToday)
        val over = left.signum() < 0
        val monthOver = p.safe.signum() < 0
        val month = monthName(p.month)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(if (over) "Over today's share by" else "Left to spend today", Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = X.muted)
        }
        Text(m.fmt(rememberCount(left.abs())), fontSize = 48.sp, fontWeight = FontWeight.Light,
            color = if (over) X.warn else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { contentDescription = (if (over) "Over by " else "") + L.fmt(left.abs()) + (if (over) "" else " left to spend today") })
        Meter(spentToday.toDouble(), share.toDouble(), X.blue, Modifier.padding(top = 10.dp, bottom = 10.dp))
        if (monthOver) Text("${m.fmt(p.safe.abs())} over your plan for $month", color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        else Muted((if (spentToday.signum() > 0) "${m.fmt(spentToday)} spent today · " else "") +
                "${m.fmt(p.safe)} for the rest of $month · ${p.daysLeft} ${if (p.daysLeft == 1) "day" else "days"}")
    }
}

private class Next(val icon: ImageVector, val over: String, val title: String, val body: String, val button: String?,
                   val second: String? = null, val act: () -> Unit = {}, val act2: () -> Unit = {})

/** The single most useful thing to do right now. */
@Composable
private fun DoNext(m: Model, p: Plan?, onReview: () -> Unit) {
    val L = m.L
    val prefs = Store.prefs(m.ctx)
    val nudged = prefs.getStringSet("nudged", emptySet())!!
    fun hush(key: String) { prefs.edit().putStringSet("nudged", nudged + key).apply(); m.tick++ }
    m.tick
    val n: Next = run {
        val probs = Store.problems(m.ctx)
        if (probs.isNotEmpty()) return@run Next(Icons.Rounded.ErrorOutline, "Needs a look", "Your laptop couldn't save a change",
            probs.first(), "OK", act = { Store.clearProblems(m.ctx); m.reload() })
        L.inbox.firstOrNull()?.let { it ->
            val amt = Ledger.parse(it.amount.toString()) ?: BigDecimal.ZERO
            return@run Next(Icons.Rounded.Sms, "${L.inbox.size} bank SMS to check", "${m.fmt(amt)} · ${it.description.ifEmpty { it.sender }}",
                "Is this right? Nothing is saved until you say so.", "Review", "Skip",
                act = { m.draft = Draft(item = it, type = it.type, from = it.account, to = it.to, amount = amt, note = it.description) },
                act2 = { m.undoable("review", m.fields("id", it.id, "action", "skip"), "Skip SMS", "Skipped") })
        }
        val soon = LocalDate.now().plusDays(3).toString()
        L.w.due(30).firstOrNull { it.rec != null && (it.overdue || it.date <= soon) }?.let { d ->
            return@run Next(Icons.Rounded.EventAvailable, if (d.overdue) "Overdue" else "Due " + dayLabel(d.date).lowercase(),
                "${d.name} · ${m.fmt(d.amount)}", "Tap Paid once it has gone through. Kharcha adds the entry for you.", "Paid",
                act = { m.undoable("recur_paid", m.fields("id", d.rec.id, "date", m.today()), "Paid ${d.name}", "Paid ${d.name} · ${L.fmt(d.amount)}") })
        }
        // a budget that's nearly gone, said once at 80% and once when it's passed
        val ym = m.today().substring(0, 7)
        val mm = L.month(ym)
        for ((c, b) in L.budgets) {
            val spent = mm.spentBy[c] ?: continue
            if (b.signum() <= 0) continue
            val level = if (spent > b) "100" else if (spent.toDouble() >= b.toDouble() * 0.8) "80" else continue
            val key = "budget:$c:$ym:$level"
            if (nudged.contains(key)) continue
            return@run Next(categoryIcon(c), "Budget", if (level == "100") "$c is over its budget" else "$c is at ${Math.round(spent.toDouble() / b.toDouble() * 100)}% of its budget",
                if (level == "100") "${m.fmt(spent)} spent against ${m.fmt(b)} for ${monthName(ym)}." else "${m.fmt(b - spent)} left of ${m.fmt(b)} for ${monthName(ym)}.", "OK", act = { hush(key) })
        }
        // last month, looked back on in the first week
        val last = java.time.YearMonth.now().minusMonths(1).toString()
        if (LocalDate.now().dayOfMonth <= 7 && !nudged.contains("review:$last") && L.month(last).spent.signum() > 0) return@run Next(Icons.Rounded.Insights, "Month in review",
            "How did ${monthName(last)} go?", "What you earned, saved and spent, and one thing to try this month.", "Show me", "Later", act = { hush("review:$last"); onReview() }, act2 = { hush("review:$last") })
        // the same bill three months running: offer to make it a regular payment
        spotRepeat(L)?.let { t ->
            val key = "repeat:" + t.title().lowercase()
            if (!nudged.contains(key)) return@run Next(Icons.Rounded.Autorenew, "Spotted", "Make ${t.title()} a monthly bill?",
                "You've paid ${m.fmt(t.amount)} for it three months running. As a regular payment, Kharcha reminds you and counts it before you spend.", "Yes", "No",
                act = {
                    val next = LocalDate.parse(t.date).plusMonths(1)
                    m.queue("recur_save", m.fields("name", t.title(), "amount", Ledger.plain(t.amount), "every", "monthly", "account", t.account, "to", "", "type", "expense",
                        "category", t.category, "kind", "bill", "end", "", "start", next.toString(), "day", next.dayOfMonth.toString()), t.title())
                    hush(key); m.say("${t.title()} is now a monthly bill")
                }, act2 = { hush(key) })
        }
        if (p != null) {
            val part = p.split.firstOrNull { !it.auto && it.to.isNotEmpty() }
            if (p.left.signum() > 0 && part != null && !p.expected) return@run Next(Icons.Rounded.Savings, "Pay yourself first",
                "Move ${m.fmt(part.amount)} to ${part.to}", "${part.name}. Do this before spending; the rest of the month then takes care of itself.",
                "Move it", act = { m.draft = Draft(type = "transfer", from = incomeAccount(L), to = part.to, amount = part.amount, note = part.name) })
            val st = p.step(p.current)
            if (st != null && st.key == "term" && st.status == "ask" && p.dependents != "yes") return@run Next(stepIcon("term"),
                "A quick question", "Does anyone depend on your income?",
                "A partner, children or parents who would struggle without it. This decides whether you need term insurance.", "Yes", "No",
                act = { m.queue("plan_save", m.fields("dependents", "yes"), "Update your plan") },
                act2 = { m.queue("plan_save", m.fields("dependents", "no"), "Update your plan") })
            if (st != null) return@run Next(stepIcon(st.key), "Your plan · step ${p.steps.indexOf(st) + 1} of ${p.steps.size}",
                Plan.TITLE[st.key] ?: "", p.action(st, L), "See how", act = { m.tab = 2 })
        }
        Next(Icons.Rounded.CheckCircle, "Do next", "You're all set today", "Nothing needs you right now.", null)
    }
    AnimatedContent(n.title + n.over, transitionSpec = { (fadeIn(tween(250)) + slideInVertically { it / 6 }) togetherWith fadeOut(tween(120)) },
        label = "next") { _ ->
        Card2(tint = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(n.icon, 36.dp, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface)
                Text(n.over, Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            Text(n.title, Modifier.padding(top = 12.dp), fontSize = 19.sp, fontWeight = FontWeight.Medium)
            Text(n.body, Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            if (n.button != null) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = n.act) { Text(n.button) }
                if (n.second != null) OutlinedButton(onClick = n.act2) { Text(n.second) }
            }
        }
    }
}

/** Where income landed this month, else the usual bank account: the "from" of a move to savings. */
internal fun incomeAccount(L: Ledger): String {
    val month = LocalDate.now().toString().substring(0, 7)
    L.txs.filter { it.type == "income" && it.date.startsWith(month) }.maxByOrNull { it.date }?.let { return it.account }
    if (L.defaultAccount.isNotEmpty()) return L.defaultAccount
    return L.accounts.firstOrNull { it.type.equals("bank", true) }?.name ?: ""
}

/** The month in four parts, with the two rarer ones as plain sentences underneath. */
@Composable
private fun Breakdown(m: Model, p: Plan, onClose: () -> Unit) {
    val base = if (p.expected) p.income else p.got
    val savings = p.setAside.add(p.left)
    val spent = p.spent.add(p.emiPaid).add(p.oldPaid)
    val free = p.safe.max(BigDecimal.ZERO)
    val slices = listOf(Slice("Savings", savings.toDouble(), X.aqua), Slice("Spent", spent.toDouble(), X.orange),
        Slice("Bills to come", p.billsLeft.toDouble(), X.orange.copy(alpha = 0.45f)), Slice("Free to spend", free.toDouble(), X.blue))
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text(monthName(p.month), fontSize = 22.sp, fontWeight = FontWeight.Medium)
            Muted((if (p.expected) "The " else "Your ") + m.fmt(base) + (if (p.expected) " you expect this month" else " this month"))
            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Ring(slices, base.toDouble(), 132.dp, 16.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Muted("Free", size = 12)
                        Text(m.cmp(free), fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Column(Modifier.padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (s in slices) if (s.value > 0 || s.label == "Free to spend") Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp)) { Surface(Modifier.fillMaxSize(), color = s.color, shape = MaterialTheme.shapes.extraSmall) {} }
                        Text(s.label, Modifier.weight(1f).padding(start = 10.dp), fontSize = 15.sp)
                        Muted(m.cmp(s.value), size = 15)
                    }
                }
            }
            Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(if (p.left.signum() > 0) "Savings: ${m.fmt(p.setAside)} moved, ${m.fmt(p.left)} still to move this month."
                else "Savings: ${m.fmt(p.setAside)} moved. This month's target of ${m.fmt(p.target)} is done.")
                if (p.oldPaid.signum() > 0) Line("Spent includes ${m.fmt(p.oldPaid)} paid towards money you owed before you started tracking.")
                if (p.shortBy.signum() > 0) Line("${m.fmt(p.shortBy)} the plan expected isn't in your bank, cash or wallets (the grey part): it went in an earlier month or isn't added yet.")
                if (p.perDay.signum() > 0) Line("Free to spend works out to about ${m.fmt(p.perDay)} a day for the ${p.daysLeft} days left.")
                if (p.safe.signum() < 0) Line("You're ${m.fmt(p.safe.abs())} over the plan this month.", MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Line(s: String, color: Color = MaterialTheme.colorScheme.onSurface) =
    Text(s, fontSize = 14.sp, lineHeight = 20.sp, color = color)

/** An expense with the same name and amount once in each of the last three months, that isn't a regular payment yet. */
internal fun spotRepeat(L: Ledger): Ledger.Tx? {
    val now = java.time.YearMonth.now()
    for (shift in 0..1) {
        val months = (0..2).map { now.minusMonths((it + shift).toLong()).toString() }
        val byName = L.txs.filter { it.type == "expense" && it.description.isNotEmpty() && months.contains(it.date.substring(0, 7)) }.groupBy { it.description.lowercase() + "|" + it.category }
        for (g in byName.values) {
            if (g.size != 3 || g.map { it.date.substring(0, 7) }.toSet().size != 3 || g.map { it.amount.stripTrailingZeros() }.toSet().size != 1) continue
            val t = g.maxByOrNull { it.date }!!
            if (L.w.recs.any { it.name.equals(t.title(), true) || (it.amount.compareTo(t.amount) == 0 && it.category.equals(t.category, true)) }) continue
            return t
        }
    }
    return null
}
