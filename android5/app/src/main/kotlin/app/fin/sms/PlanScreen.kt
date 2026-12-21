@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil

/** Money words, in two lines each. Shown wherever a step mentions them. */
internal val MEANINGS = linkedMapOf(
    "Emergency fund" to "Money kept only for surprises: losing a job, a hospital bill, a big repair. With it, a bad month doesn't turn into debt.",
    "Sweep-in FD" to "A fixed deposit linked to your savings account. It earns FD interest, and the bank pulls money back automatically when you need it.",
    "Liquid fund" to "A mutual fund that lends for a few days or weeks at a time. It's low risk and you can take money out in about a day.",
    "FD" to "Fixed deposit: you leave money with a bank for a set time and get a fixed interest rate.",
    "RD" to "Recurring deposit: like an FD, but you put in a fixed amount every month.",
    "SIP" to "Systematic investment plan: the same amount goes into a mutual fund every month, automatically.",
    "Index fund" to "A mutual fund that simply buys every company in an index like the Nifty 50. Low fees, and it grows with the market.",
    "Term plan" to "Life insurance that pays your family a large sum only if you die during the term. No payout otherwise, which is why it's cheap.",
    "Health cover" to "The most a health insurance policy pays for hospital bills in a year. Also called the sum insured.",
    "Super top-up" to "A cheap extra health policy that starts paying once a year's bills pass a set amount, on top of your main policy.",
    "Premium" to "What you pay the insurer, usually once a year, to keep a policy running.",
    "EMI" to "Equated monthly instalment: the fixed amount you pay on a loan each month.",
    "Net worth" to "Everything you own minus everything you owe.",
    "Card debt" to "A credit card balance you didn't pay in full by the due date. It's charged 30–48% a year.",
)

private val WORDS = mapOf("starter" to listOf("Emergency fund", "Sweep-in FD"), "health" to listOf("Health cover", "Super top-up", "Premium"),
    "term" to listOf("Term plan", "Premium"), "debt" to listOf("Card debt", "EMI"), "full" to listOf("Emergency fund", "Sweep-in FD", "Liquid fund"),
    "invest" to listOf("SIP", "Index fund", "FD", "RD"))

/** Chips for money words; tap one for what it means. */
@Composable
internal fun WordChips(words: List<String>) {
    var open by remember { mutableStateOf<String?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (w in words) AssistChip(onClick = { open = w }, label = { Text(w) }, leadingIcon = { Icon(Icons.Rounded.HelpOutline, null, Modifier.size(16.dp)) })
    }
    open?.let { w ->
        AlertDialog(onDismissRequest = { open = null }, title = { Text(w) }, text = { Text(MEANINGS[w] ?: "") },
            confirmButton = { TextButton(onClick = { open = null }) { Text("Got it") } })
    }
}

@Composable
internal fun PlanScreen(m: Model) {
    val L = m.L
    val p = m.plan
    var about by remember { mutableStateOf(false) }
    var lesson by remember { mutableStateOf<String?>(null) }
    var goal by remember { mutableStateOf<Wealth.Goal?>(null) }
    var newGoal by remember { mutableStateOf<Map<String, String>?>(null) }
    var freedom by remember { mutableStateOf(false) }
    var afford by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf(false) }
    var policy by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Plan", if (p != null && p.streak > 0) "${p.streak} ${if (p.streak == 1) "month" else "months"} in a row of saving first" else null) {
            TextButton(onClick = { about = true }) { Text("About you") }
        }
        if (p == null) { Muted("Your plan shows up here after the first sync.", Modifier.padding(20.dp), 15); return@Column }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ThisMonth(m, p)
            // ---- the path
            Card2 {
                Text("Your path", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Muted("Do the steps in order. Kharcha keeps this up to date as you add what you earn, spend and save.", Modifier.padding(top = 2.dp, bottom = 8.dp), 13)
                p.steps.forEachIndexed { i, st ->
                    val now = st.key == p.current
                    val done = st.status == "done"
                    val skip = st.status == "skip"
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { lesson = st.key }.padding(vertical = 8.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(when { done -> X.good; now -> MaterialTheme.colorScheme.primary; else -> X.soft })
                                .then(if (skip) Modifier.border(1.dp, X.line, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                                Icon(if (done) Icons.Rounded.Check else stepIcon(st.key), null, Modifier.size(20.dp), tint = if (done || now) Color.White else X.muted)
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Plan.TITLE[st.key] ?: "", Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (now) FontWeight.Medium else FontWeight.Normal,
                                    color = if (done || skip) X.muted else MaterialTheme.colorScheme.onSurface)
                                Text(when { done -> "Done"; skip -> "Not needed"; now -> "Now"; else -> "Later" }, fontSize = 13.sp,
                                    color = when { done -> X.good; now -> MaterialTheme.colorScheme.primary; else -> X.muted })
                            }
                            Muted(p.action(st, L), size = 14)
                            if (now) {
                                if (st.target.signum() > 0 && st.key != "invest" && st.key != "debt") {
                                    Meter(st.have.toDouble(), st.target.toDouble(), X.aqua, Modifier.padding(top = 8.dp))
                                    Muted("${m.cmp(st.have)} of ${m.cmp(st.target)}", Modifier.padding(top = 2.dp), 12)
                                }
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val part = p.split.firstOrNull { it.key == st.key && !it.auto }
                                    when {
                                        st.status == "ask" -> Button(onClick = { about = true }) { Text("Answer") }
                                        st.key == "starter" || st.key == "full" -> if (p.emergency.isEmpty()) Button(onClick = {
                                                // its own account, so the money isn't spent by accident
                                                var n = "Emergency fund"; var k = 2
                                                while (L.account(n) != null) n = "Emergency fund " + k++
                                                Store.addOp(m.ctx, "account_add", m.fields("name", n, "type", "savings", "opening", "0"), "New account $n")
                                                m.queue("plan_save", m.fields("emergency", n), "Update your plan")
                                                m.say("Added \"$n\". Money you move there counts as your emergency fund.")
                                            }) { Text("Set up its account") }
                                            else Button(onClick = { m.draft = Draft(type = "transfer", from = incomeAccount(L), to = p.emergency[0], amount = part?.amount ?: st.gap, note = Plan.TITLE[st.key] ?: "") }) { Text("Move money") }
                                        st.key == "health" || st.key == "term" -> Button(onClick = { policy = st.key }) { Text("I've bought one") }
                                        st.key == "debt" -> Button(onClick = { m.draft = Draft(type = "transfer", from = incomeAccount(L), to = p.cards.firstOrNull { it.carried.signum() > 0 }?.name ?: "", amount = st.target, note = "Card bill") }) { Text("Pay the card") }
                                        else -> Button(onClick = { if (p.corpus == null) freedom = true else newGoal = emptyMap() }) { Text(if (p.corpus == null) "Set financial freedom" else "Add a goal") }
                                    }
                                    OutlinedButton(onClick = { lesson = st.key }) { Text("Why this?") }
                                }
                            }
                        }
                    }
                }
            }
            // ---- goals
            Card2 {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Goals", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    TextButton(onClick = { newGoal = emptyMap() }) { Text("Add a goal") }
                }
                val all = L.w.goalStatuses()
                if (all.isEmpty()) Muted("A scooter, a trip, a house deposit: add what you're saving for and Kharcha says how much a month it needs.")
                for (s in all) GoalRow(m, s) { if (s.goal.kind == "corpus") freedom = true else goal = s.goal }
                if (all.any { it.goal.kind != "corpus" && it.accounts.isEmpty() && it.status != "done" })
                    Muted("A goal with no account doesn't know what you've saved. Open it and pick where its money is kept.", Modifier.padding(top = 4.dp), 12)
                if (all.none { it.goal.kind == "corpus" }) TextButton(onClick = { freedom = true }) { Text("Set your financial freedom goal") }
            }
            // ---- tools
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Card2(Modifier.weight(1f), onClick = { afford = true }) {
                    Icon(Icons.Rounded.ShoppingBag, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Can I afford this?", Modifier.padding(top = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Muted("Type a price", size = 13)
                }
                Card2(Modifier.weight(1f), onClick = { review = true }) {
                    Icon(Icons.Rounded.Insights, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Month in review", Modifier.padding(top = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Muted(monthName(YearMonth.now().minusMonths(1).toString()), size = 13)
                }
            }
            Muted(Plan.NOTE, size = 12)
        }
    }
    if (about && p != null) AboutYou(m, p) { about = false }
    lesson?.let { k -> if (p != null) Lesson(p, k, L) { lesson = null } }
    goal?.let { g -> GoalForm(m, g, emptyMap()) { goal = null } }
    newGoal?.let { pre -> GoalForm(m, null, pre) { newGoal = null } }
    if (freedom) FreedomForm(m) { freedom = false }
    if (afford && p != null) Afford(m, p, onGoal = { newGoal = it; afford = false }) { afford = false }
    if (review) Review(m) { review = false }
    policy?.let { k -> PolicyForm(m, null, k) { policy = null } }
}

/** Payday: where this month's income goes, one tap per move. */
@Composable
private fun ThisMonth(m: Model, p: Plan) {
    val L = m.L
    val base = if (p.expected) p.income else p.got
    if (base.signum() <= 0) return
    Card2(tint = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(listOf(Slice("Moved", p.setAside.toDouble(), X.aqua)), p.target.max(p.setAside).toDouble(), 52.dp, 7.dp) {
                Icon(Icons.Rounded.Savings, null, Modifier.size(22.dp), tint = X.aqua)
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(if (p.expected) "When your ${m.cmp(base)} comes in" else "${m.cmp(base)} came in", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(if (p.left.signum() > 0) "Pay yourself first: ${m.fmt(p.setAside)} of ${m.fmt(p.target)} moved" else "Saved first: ${m.fmt(p.setAside)} moved. Done for this month.", fontSize = 14.sp)
            }
        }
        if (p.left.signum() > 0) for (part in p.split) {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(stepIcon(part.key), 34.dp, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(part.name, fontSize = 15.sp)
                    Text(if (part.auto) "Goes by itself (SIP)" else if (part.to.isEmpty()) "Pick an account for it in About you" else "to ${part.to}", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
                Text(m.fmt(part.amount), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (!part.auto && part.to.isNotEmpty() && !p.expected) FilledTonalButton(onClick = {
                    m.draft = Draft(type = "transfer", from = incomeAccount(L), to = part.to, amount = part.amount, note = part.name)
                }, Modifier.padding(start = 8.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Move") }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Text((if (p.billsLeft.signum() > 0) "Bills still to come: ${m.fmt(p.billsLeft)}. " else "") +
                (if (p.safe.signum() >= 0) "Free to spend: ${m.fmt(p.safe)}" + (if (p.perDay.signum() > 0) ", about ${m.fmt(p.perDay)} a day." else ".")
                else "You're ${m.fmt(p.safe.abs())} over the plan."), fontSize = 14.sp)
    }
}

@Composable
private fun GoalRow(m: Model, s: Wealth.Status, onClick: () -> Unit) {
    val corpus = s.goal.kind == "corpus"
    val state = when { s.status == "done" -> "Reached"; s.status == "on_track" -> "On track"; s.have <= 0 && s.monthly <= 0 -> "Not started"; else -> "Needs more" }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Ring(listOf(Slice("", s.progress, if (s.status == "done") X.good else X.blue)), 1.0, 46.dp, 6.dp) {
            Icon(if (corpus) Icons.Rounded.Flag else categoryIcon(s.goal.name), null, Modifier.size(20.dp), tint = X.muted)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(s.goal.name, fontSize = 16.sp)
            Muted("${Math.round(s.progress * 100)}% there · ${m.cmp(s.have)} of ${m.cmp(s.target)}" + if (s.date.length >= 7) " · by ${monthName(s.date.substring(0, 7)).take(3)} ${s.date.substring(0, 4)}" else "", size = 13)
            if (s.status != "done" && s.need > 0) Muted("Needs ${m.cmp(s.need)} a month" + if (s.monthly > 0) " · you put in ${m.cmp(s.monthly)}" else "", size = 13)
            val into = s.accounts.firstOrNull()
            val pot = into != null && isPot(m.L.account(into))
            if (pot) Muted("Set aside inside ${homeOf(m, into!!)}", size = 12)
            // one tap to put money towards it: from the bank it's kept in (a pot), else where income lands
            if (!corpus && s.status != "done" && into != null) FilledTonalButton(onClick = {
                val from = if (pot) homeOf(m, into) else incomeAccount(m.L)
                m.draft = Draft(type = "transfer", from = from, to = into, amount = if (s.need >= 1) java.math.BigDecimal(Math.round(s.need)) else null, note = s.goal.name)
            }, Modifier.padding(top = 6.dp).height(34.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Set aside", fontSize = 13.sp) }
        }
        Text(state, fontSize = 13.sp, color = when (state) { "Reached", "On track" -> X.good; "Needs more" -> X.warn; else -> X.muted })
    }
}

/** The one-minute lesson for a step: why it comes now, what to look out for, and the words it uses. */
@Composable
private fun Lesson(p: Plan, key: String, L: Ledger, onClose: () -> Unit) {
    val st = p.step(key)
    Sheet(Plan.TITLE[key] ?: "", onClose) {
        Muted(Plan.SHORT[key] ?: "")
        if (st != null) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Text(p.action(st, L), Modifier.fillMaxWidth().padding(14.dp), fontSize = 15.sp)
        }
        Text("Why it comes here", fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Text(Plan.WHY[key] ?: "", fontSize = 15.sp, lineHeight = 22.sp)
        Text("Good to know", fontWeight = FontWeight.Medium, fontSize = 15.sp)
        for (t in Plan.TIPS[key] ?: emptyArray()) Row {
            Text("•", Modifier.width(18.dp), color = X.muted)
            Text(t, fontSize = 15.sp, lineHeight = 22.sp)
        }
        Text("Words used", fontWeight = FontWeight.Medium, fontSize = 15.sp)
        WordChips(WORDS[key] ?: emptyList())
        Muted(Plan.NOTE, size = 12)
    }
}

@Composable
internal fun AboutYou(m: Model, p: Plan, onClose: () -> Unit) {
    val L = m.L
    val prof = L.w.plan
    val rule = (prof["save"] ?: "").ifEmpty { Plan.DEFAULT_SAVE }
    val pct = rule.endsWith("%")
    val accounts = L.accounts.filter { !it.closed && it.cls() != "owe" && it.cls() != "owed" }.map { it.name }
    FormSheet("About you", listOf(
        Field("income", "Monthly take-home pay", "money", help = if ((prof["income"] ?: "").isEmpty() && p.income.signum() > 0) "Left empty, Kharcha uses ${L.fmt(p.income)} from your entries." else ""),
        Field("costs", "What a normal month costs", "money", help = if ((prof["costs"] ?: "").isEmpty() && p.costs.signum() > 0) "Left empty, Kharcha uses ${L.fmt(p.costs)} from your entries." else ""),
        Field("savehow", "Set aside each month, before spending", "pick", listOf("10%" to "10%", "20%" to "20%", "30%" to "30%", "own" to "A fixed amount")),
        Field("saveown", "Fixed amount each month", "money", show = { it["savehow"] == "own" }),
        Field("family", "People in your household", "number"),
        Field("dependents", "Does anyone depend on your income?", "pick", listOf("yes" to "Yes", "no" to "No")),
        Field("emergency", "Where your emergency fund is kept", "pick", accounts.map { it to it }),
        Field("months", "Full emergency fund covers", "pick", listOf("3" to "3 months", "6" to "6 months", "9" to "9 months", "12" to "12 months")),
        Field("work_health", "Health cover from work, if any", "money"),
    ), mapOf("income" to (prof["income"] ?: ""), "costs" to (prof["costs"] ?: ""),
        "savehow" to if (pct && rule in listOf("10%", "20%", "30%")) rule else "own", "saveown" to if (pct && rule in listOf("10%", "20%", "30%")) "" else rule,
        "family" to (prof["family"] ?: "").ifEmpty { "1" }, "dependents" to (prof["dependents"] ?: ""), "emergency" to (p.emergency.firstOrNull() ?: ""),
        "months" to p.months.toString(), "work_health" to (prof["work_health"] ?: "")),
        intro = "These answers shape your plan. Anything left empty comes from your entries.", onClose = onClose,
        validate = { if (it["savehow"] == "own" && (it["saveown"] ?: "").let { s -> Plan.parseSave(s)[1] as BigDecimal }.signum() <= 0) "Type how much to set aside each month." else null }) { v ->
        fun num(k: String) = money(v[k])?.let { Ledger.plain(it) } ?: ""
        m.queue("plan_save", m.fields("income", num("income"), "costs", num("costs"), "save", if (v["savehow"] == "own") v["saveown"]!!.trim() else v["savehow"],
            "family", (v["family"] ?: "1").ifEmpty { "1" }, "dependents", v["dependents"] ?: "", "months", v["months"] ?: "6",
            "emergency", v["emergency"] ?: "", "work_health", num("work_health")), "Update your plan")
        m.say("Plan updated"); onClose()
    }
}

@Composable
internal fun GoalForm(m: Model, edit: Wealth.Goal?, pre: Map<String, String>, onClose: () -> Unit) {
    val L = m.L
    val accounts = L.accounts.filter { !it.closed && it.cls() != "owe" && it.cls() != "owed" }.map { it.name to it.name }
    // most people keep goal money in their bank account: a pot keeps it apart there without opening a new account
    val banks = L.accounts.filter { !it.closed && it.type.lowercase() in setOf("bank", "wallet") }.map { it.name }
    val linked = edit?.linked() ?: emptyList()
    val oldPot = linked.singleOrNull()?.takeIf { isPot(L.account(it)) }
    val where = (if (oldPot != null) listOf("pot:" + homeOf(m, oldPot) to "Set aside inside ${homeOf(m, oldPot)}") else banks.map { "pot:$it" to "Set aside inside $it" }) +
            ("own" to "Accounts I pick")
    val first = when {
        oldPot != null -> "pot:" + homeOf(m, oldPot)
        linked.isNotEmpty() || banks.isEmpty() -> "own"
        else -> "pot:" + (incomeAccount(L).takeIf { it in banks } ?: banks.first())
    }
    FormSheet(if (edit == null) "New goal" else edit.name, listOf(
        Field("name", "What are you saving for?", hint = "Scooter, trip, house deposit"),
        Field("target", "What it costs today", "money", help = "Kharcha adds rising prices for you."),
        Field("date", "When you want it", "date"),
        Field("where", "Where will its money be?", "pick", where,
            help = "Set aside inside your bank: the money stays in your bank account, Kharcha just keeps it apart so it isn't spent, and your bank balance still matches."),
        Field("accounts", "Money for it is kept in", "multi", accounts, help = "What's in these accounts counts towards the goal.", show = { it["where"] == "own" }),
    ), (if (edit != null) mapOf("name" to edit.name, "target" to Ledger.plain(edit.target), "date" to (if (edit.date.length == 7) edit.date + "-01" else edit.date), "accounts" to edit.accounts)
    else pre) + ("where" to first), deleteLabel = if (edit != null) "Remove this goal" else null,
        onDelete = { m.drop("goal_remove", "Remove goal ${edit!!.name}", edit.id, edit.opId); onClose() }, onClose = onClose,
        validate = {
            when {
                (it["name"] ?: "").isBlank() -> "Give the goal a name."
                money(it["target"]) == null -> "Type what it costs today."
                (it["date"] ?: "").length < 7 || it["date"]!!.substring(0, 7) <= LocalDate.now().toString().substring(0, 7) -> "Pick a month in the future."
                else -> null
            }
        }) { v ->
        val name = v["name"]!!.trim()
        var keep = v["accounts"] ?: ""
        val w = v["where"] ?: "own"
        if (w.startsWith("pot:")) {
            // its own pot inside the bank: made now if the goal doesn't have one yet
            keep = oldPot ?: potName(L, name).also { pot ->
                Store.addOp(m.ctx, "account_add", m.fields("name", pot, "type", "pot", "opening", "0"), "New pot $pot")
                Store.prefs(m.ctx).edit().putString("pot_home:$pot", w.removePrefix("pot:")).apply()
            }
        }
        m.put("goal_save", m.fields("kind", edit?.kind ?: "goal", "name", name, "target", Ledger.plain(money(v["target"])!!), "date", v["date"]!!.substring(0, 7),
            "accounts", keep, "inflation", edit?.inflation ?: "", "ret", edit?.ret ?: ""), "Goal $name", edit?.id, edit?.opId)
        m.say(if (w.startsWith("pot:") && oldPot == null) "Goal saved. Tap Set aside to put money towards it." else "Goal saved"); onClose()
    }
}

@Composable
internal fun FreedomForm(m: Model, onClose: () -> Unit) {
    val edit = m.L.w.corpus()
    val q = edit?.params ?: emptyMap()
    FormSheet("Financial freedom", listOf(
        Field("age", "Your age now", "number"), Field("retire", "Age you'd like work to be optional", "number"),
        Field("expense", "Monthly costs to cover, in today's money", "money", help = "Left empty, Kharcha uses your average month."),
        Field("target", "Or your own target amount", "money", help = "If you already have a number in mind."),
        Field("ret", "Returns till then, % a year", "money"), Field("post", "Returns after, % a year", "money"),
        Field("inflation", "Prices rise, % a year", "money"), Field("life", "Plan until age", "number"),
    ), mapOf("age" to (q["age"] ?: ""), "retire" to (q["retire"] ?: ""), "expense" to (q["expense"] ?: ""), "target" to (q["target"] ?: ""),
        "ret" to (edit?.ret ?: "").ifEmpty { "11" }, "post" to (q["post"] ?: "").ifEmpty { "7" }, "inflation" to (edit?.inflation ?: "").ifEmpty { "6" }, "life" to (q["life"] ?: "").ifEmpty { "85" }),
        intro = "The amount that lets your investments pay your costs, so working becomes a choice.",
        deleteLabel = if (edit != null) "Remove this goal" else null, onDelete = { m.drop("goal_remove", "Remove financial freedom", edit!!.id, edit.opId); onClose() }, onClose = onClose,
        validate = {
            val a = (it["age"] ?: "").trim().toIntOrNull(); val r = (it["retire"] ?: "").trim().toIntOrNull()
            when {
                a == null || a < 15 || a > 90 -> "Type your age."
                r == null || r <= a -> "Pick an age later than your age now."
                (it["target"] ?: "").isNotBlank() && money(it["target"]) == null -> "The target isn't a number."
                else -> null
            }
        }) { v ->
        fun t(k: String) = (v[k] ?: "").trim()
        m.put("goal_save", m.fields("kind", "corpus", "name", "Financial freedom", "age", t("age"), "target", money(v["target"])?.let { Ledger.plain(it) } ?: "", "replace", true,
            "retire", t("retire"), "expense", money(v["expense"])?.let { Ledger.plain(it) } ?: "", "life", t("life"), "post", t("post"), "inflation", t("inflation"), "ret", t("ret")),
            "Financial freedom at " + t("retire"), edit?.id, edit?.opId)
        m.say("Saved"); onClose()
    }
}

/** A price in, a straight answer out. Fixed rules: this month's free money first, then what a usual month leaves. */
@Composable
private fun Afford(m: Model, p: Plan, onGoal: (Map<String, String>) -> Unit, onClose: () -> Unit) {
    val L = m.L
    var text by remember { mutableStateOf("") }
    var what by remember { mutableStateOf("") }
    val price = money(text)
    Sheet("Can I afford this?", onClose) {
        OutlinedTextField(what, { what = it }, Modifier.fillMaxWidth(), label = { Text("What is it? (optional)") }, singleLine = true, shape = MaterialTheme.shapes.medium)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Price") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        if (price != null) {
            val free = p.safe.max(BigDecimal.ZERO)
            val spare = p.income.subtract(p.costs).subtract(Plan.saveTarget(p.save, p.income)).max(BigDecimal.ZERO)
            val base = p.current == "starter" || p.current == "debt"
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (price <= free) {
                        val rest = free - price
                        Text("Yes, from this month's free money.", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text("You'd have ${L.fmt(rest)} left for the ${p.daysLeft} days to go" + (if (p.daysLeft > 0) ", about ${L.fmt(rest.divide(BigDecimal(maxOf(p.daysLeft, 1)), 0, RoundingMode.DOWN))} a day." else "."), fontSize = 15.sp)
                        if (base) Text("One thing first: you're still on \"${Plan.TITLE[p.current]}\". If this can wait, finish that step.", fontSize = 14.sp)
                    } else if (spare.signum() > 0) {
                        val months = ceil((price - free).toDouble() / spare.toDouble()).toInt().coerceAtLeast(1)
                        Text(if (months == 1) "Not this month. Next month, yes." else "Not yet: about $months months away.", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text("This month has ${L.fmt(free)} free. A usual month leaves you about ${L.fmt(spare)} after costs and savings.", fontSize = 15.sp)
                        Text("Don't use your emergency fund or a card for it. Make it a goal and Kharcha tracks it.", fontSize = 14.sp)
                        Button(onClick = { onGoal(mapOf("name" to what.trim(), "target" to Ledger.plain(price), "date" to LocalDate.now().plusMonths(months.toLong() + 1).withDayOfMonth(1).toString())) }) { Text("Make it a goal") }
                    } else {
                        Text("Not from your income as it stands.", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text("Your usual costs and savings already take a whole month's income, and this month has ${L.fmt(free)} free.", fontSize = 15.sp)
                        Text("Don't use your emergency fund or a card for it. Make it a goal to see what it needs each month.", fontSize = 14.sp)
                        Button(onClick = { onGoal(mapOf("name" to what.trim(), "target" to Ledger.plain(price))) }) { Text("Make it a goal") }
                    }
                }
            }
        } else Muted("Type the price and Kharcha answers from this month's free money and what a usual month leaves you.")
    }
}

/** Last month in one screen: earned, saved, spent, what changed, and one thing to try. */
@Composable
internal fun Review(m: Model, onClose: () -> Unit) {
    val L = m.L
    val last = YearMonth.now().minusMonths(1)
    val before = last.minusMonths(1)
    val p = remember(L) { Plan.of(L, last.atEndOfMonth()) }
    val a = L.month(last.toString())
    val b = L.month(before.toString())
    Sheet(monthName(last.toString()) + " in review", onClose) {
        if (a.income.signum() == 0 && a.spent.signum() == 0) { Muted("Nothing was added for ${monthName(last.toString())}. Next month's review shows up here on the 1st."); return@Sheet }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, v, c) in listOf(Triple("Earned", a.income, X.good), Triple("Saved", p.setAside, X.aqua), Triple("Spent", a.spent, X.orange)))
                Surface(Modifier.weight(1f), color = X.soft, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(12.dp)) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                        Text(m.cmp(v), Modifier.padding(top = 6.dp), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Muted(label, size = 13)
                    }
                }
        }
        if (p.target.signum() > 0) Text(if (p.setAside >= p.target) "You saved first: ${m.fmt(p.setAside)} against a target of ${m.fmt(p.target)}."
            else "You saved ${m.fmt(p.setAside)} of the ${m.fmt(p.target)} you planned.", fontSize = 15.sp)
        if (b.spent.signum() > 0) {
            val diff = a.spent - b.spent
            Text(if (diff.signum() > 0) "Spending was ${m.fmt(diff)} more than ${monthName(before.toString())}." else "Spending was ${m.fmt(diff.abs())} less than ${monthName(before.toString())}.", fontSize = 15.sp)
        }
        val top = a.spentBy.entries.sortedByDescending { it.value }.take(3)
        if (top.isNotEmpty()) {
            Text("Where it went", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            for (e in top) Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(categoryIcon(e.key), 32.dp)
                Text(e.key, Modifier.weight(1f).padding(start = 12.dp), fontSize = 15.sp)
                Text(m.fmt(e.value), fontSize = 15.sp)
            }
        }
        val rise = a.spentBy.entries.map { it.key to (it.value - (b.spentBy[it.key] ?: BigDecimal.ZERO)) }.filter { b.spentBy.containsKey(it.first) }.maxByOrNull { it.second }
        val tip = when {
            p.target.signum() > 0 && p.setAside < p.target -> "This month, move your savings on the day your income arrives, before anything else."
            rise != null && rise.second.signum() > 0 && rise.second.toDouble() > a.spent.toDouble() * 0.05 -> "${rise.first} went up by ${m.fmt(rise.second)}. A budget on it would warn you at 80%."
            a.income.signum() > 0 && a.spent > a.income -> "You spent more than you earned. Look at the biggest category first."
            else -> "Steady month. Keep saving first and the plan takes care of the rest."
        }
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Row(Modifier.fillMaxWidth().padding(14.dp)) {
                Icon(Icons.Rounded.Lightbulb, null, tint = MaterialTheme.colorScheme.primary)
                Text(tip, Modifier.padding(start = 12.dp), fontSize = 15.sp)
            }
        }
    }
}
