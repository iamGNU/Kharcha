@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

private val MONEY_TYPES = listOf("bank" to "Bank", "cash" to "Cash", "card" to "Card", "wallet" to "Wallet", "savings" to "Savings", "loan" to "Loan")
private val INVEST_TYPES = listOf("mf" to "Mutual fund", "stocks" to "Stocks", "ppf" to "PPF", "epf" to "EPF", "nps" to "NPS", "gold" to "Gold", "investment" to "Other")
private val REC_KINDS = listOf("sip" to "SIP", "rd" to "RD", "emi" to "EMI", "premium" to "Insurance", "bill" to "Bill", "subscription" to "Subscription", "income" to "Salary")
private val EVERY = listOf("monthly" to "Monthly", "quarterly" to "Quarterly", "half-yearly" to "Half-yearly", "yearly" to "Yearly")
private val POLICY_TYPES = listOf("health" to "Health", "term" to "Term", "life" to "Life", "vehicle" to "Vehicle", "home" to "Home", "travel" to "Travel", "other" to "Other")
private val GROUPS = listOf("cash" to "Cash & bank", "equity" to "Investments", "debt" to "Deposits & safe investments", "gold" to "Gold", "owed" to "Owed to you", "owe" to "You owe")

@Composable
internal fun WealthScreen(m: Model) {
    val L = m.L
    var account by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var rec by remember { mutableStateOf<Wealth.Rec?>(null) }
    var policy by remember { mutableStateOf<Wealth.Policy?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Wealth") { TextButton(onClick = { menu = true }) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" Add") } }
        if (!L.loaded) { Muted("Your accounts show up here after the first sync.", Modifier.padding(20.dp), 15); return@Column }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NetWorth(m)
            Allocation(m)
            // ---- accounts, by kind. A pot shows inside the bank account it's kept in, as on your bank app
            val homes = remember(L) { potHomes(L) }
            for ((cls, title) in GROUPS) {
                val list = L.accounts.filter { !it.closed && it.cls() == cls && !(isPot(it) && homes.containsKey(it.name)) }
                if (list.isEmpty()) continue
                Card2 {
                    Row {
                        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Muted(m.cmp(L.accounts.filter { !it.closed && it.cls() == cls }.fold(BigDecimal.ZERO) { a, x -> a + x.value }.abs()), size = 15)
                    }
                    for (a in list) AccountRow(m, a, potsIn(L, a.name, homes)) { account = a.name }
                }
            }
            // ---- what's coming
            val due = L.w.due(30)
            if (due.isNotEmpty()) Card2 {
                Text("Coming up", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                for (d in due) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    DateTile(d.date, d.overdue)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(d.name, fontSize = 15.sp)
                        Muted(m.fmt(d.amount) + if (d.overdue) " · overdue" else "", size = 13)
                    }
                    if (d.rec != null) FilledTonalButton(onClick = {
                        m.undoable("recur_paid", m.fields("id", d.rec.id), "Paid ${d.name}", "Paid ${d.name} · ${L.fmt(d.amount)}")
                    }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Paid") }
                }
            }
            // ---- regular payments with what they cost a year
            val recs = L.w.recs.filter { Wealth.active(it) }
            Card2 {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Regular payments", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    TextButton(onClick = { adding = "rec" }) { Text("Add") }
                }
                if (recs.isEmpty()) Muted("SIPs, EMIs, bills and subscriptions: add them once and Kharcha shows when each is due and tracks them.")
                val out = recs.filter { it.type != "income" }
                if (out.isNotEmpty()) Muted("${m.cmp(out.fold(BigDecimal.ZERO) { a, r -> a + Wealth.monthlyAmount(r) })} a month · ${m.cmp(out.fold(BigDecimal.ZERO) { a, r -> a + Wealth.monthlyAmount(r) } * BigDecimal(12))} a year", size = 13)
                for (r in recs.sortedByDescending { Wealth.monthlyAmount(it) }) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { rec = r }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(recIcon(r.kind), 36.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(r.name, fontSize = 15.sp)
                        Muted(EVERY.firstOrNull { it.first == r.every }?.second.orEmpty() + " · " + m.cmp(Wealth.monthlyAmount(r) * BigDecimal(12)) + " a year", size = 13)
                    }
                    Text(m.fmt(r.amount), fontSize = 15.sp)
                }
            }
            // ---- insurance
            Card2 {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Insurance", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    TextButton(onClick = { adding = "policy" }) { Text("Add") }
                }
                if (L.w.policies.isEmpty()) Muted("Add your health and term policies so the plan knows your cover and shows when they're due to renew.")
                for (p in L.w.policies) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { policy = p }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(if (p.type == "health") Icons.Rounded.MedicalServices else Icons.Rounded.Shield, 36.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(p.name, fontSize = 15.sp)
                        Muted("Cover " + m.cmp(p.cover) + if (p.renews.isNotEmpty()) " · renews " + dayLabel(p.renews) else "", size = 13)
                    }
                    if (p.premium.signum() > 0) Muted(m.cmp(p.premium), size = 14)
                }
            }
            // ---- lent and borrowed, without setting up accounts
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { adding = "lent" }, Modifier.weight(1f)) { Text("I lent money") }
                OutlinedButton(onClick = { adding = "borrowed" }, Modifier.weight(1f)) { Text("I borrowed") }
            }
        }
    }
    if (menu) Sheet("Add", { menu = false }) {
        for ((k, label, icon) in listOf(Triple("account", "Bank, cash, card or wallet", Icons.Rounded.AccountBalance), Triple("invest", "Investment", Icons.Rounded.TrendingUp),
            Triple("fd", "Fixed deposit", Icons.Rounded.Lock), Triple("rec", "SIP, EMI, bill or subscription", Icons.Rounded.Autorenew),
            Triple("policy", "Insurance policy", Icons.Rounded.Shield), Triple("lent", "Money I lent", Icons.Rounded.Handshake)))
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { menu = false; adding = k }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(icon); Text(label, Modifier.padding(start = 14.dp), fontSize = 16.sp)
            }
    }
    when (adding) {
        "account" -> AccountForm(m, false) { adding = null }
        "invest" -> AccountForm(m, true) { adding = null }
        "fd" -> FdForm(m) { adding = null }
        "rec" -> RecForm(m, null) { adding = null }
        "policy" -> PolicyForm(m, null, "health") { adding = null }
        "lent" -> LentForm(m, true) { adding = null }
        "borrowed" -> LentForm(m, false) { adding = null }
    }
    rec?.let { r -> RecForm(m, r) { rec = null } }
    policy?.let { p -> PolicyForm(m, p, p.type) { policy = null } }
    account?.let { n -> L.account(n)?.let { a -> key(n) { AccountSheet(m, a, onOpen = { account = it }) { account = null } } } ?: run { account = null } }
}

internal fun recIcon(kind: String) = when (kind) {
    "sip", "rd" -> Icons.Rounded.TrendingUp; "emi" -> Icons.Rounded.Receipt; "premium" -> Icons.Rounded.Shield
    "income" -> Icons.Rounded.Work; "subscription" -> Icons.Rounded.Autorenew; else -> Icons.Rounded.Lightbulb
}

@Composable
internal fun DateTile(iso: String, late: Boolean) {
    val d = try { LocalDate.parse(iso) } catch (e: RuntimeException) { LocalDate.now() }
    Surface(color = if (late) MaterialTheme.colorScheme.error.copy(alpha = 0.12f) else X.soft, shape = MaterialTheme.shapes.small) {
        Column(Modifier.width(44.dp).padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(d.dayOfMonth.toString(), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Muted(monthName(iso.substring(0, 7)).take(3), size = 11)
        }
    }
}

@Composable
private fun AccountRow(m: Model, a: Ledger.Account, pots: List<Ledger.Account> = emptyList(), onClick: () -> Unit) {
    val invest = Wealth.INVEST.contains(a.cls())
    val gain = a.value - a.invested
    val aside = pots.fold(BigDecimal.ZERO) { s, p -> s + p.value }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(accountIcon(a.type), 36.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(a.name, fontSize = 15.sp)
            if (invest && a.invested.signum() > 0 && gain.signum() != 0) Text((if (gain.signum() > 0) "▲ " else "▼ ") + m.cmp(gain.abs()) + " " +
                    (gain.multiply(BigDecimal(100)).divide(a.invested, 1, RoundingMode.HALF_UP)).abs().toPlainString() + "%", fontSize = 13.sp,
                color = if (gain.signum() > 0) X.good else MaterialTheme.colorScheme.error)
            else if (a.cls() == "owe" && a.value.signum() < 0) Muted("You owe", size = 13)
            else if (pots.isNotEmpty()) Muted("${m.cmp(a.value)} free · ${m.cmp(aside)} set aside for ${pots.joinToString(", ") { it.name }}", size = 13)
            else if (isPot(a)) Muted("Set aside", size = 13)
        }
        Text(m.fmt((a.value + aside).abs()), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** Net worth with its line; touch and drag along it for any month. */
@Composable
private fun NetWorth(m: Model) {
    val L = m.L
    val pts = remember(L) { L.w.monthEnds(LocalDate.now()) }
    val now = L.w.netWorth()
    var at by remember { mutableStateOf(-1) }
    val change = if (pts.size >= 2) now - pts[pts.size - 2].value else null
    Card2 {
        Muted(if (at >= 0) monthName(pts[at].month) + " " + pts[at].month.substring(0, 4) else "Net worth")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.fmt(if (at >= 0) pts[at].value else rememberCount(now)), fontSize = 38.sp, fontWeight = FontWeight.Light)
            if (at < 0 && change != null && change.signum() != 0) Surface(Modifier.padding(start = 10.dp), color = (if (change.signum() > 0) X.good else MaterialTheme.colorScheme.error).copy(alpha = 0.12f), shape = MaterialTheme.shapes.small) {
                Text((if (change.signum() > 0) "▲ " else "▼ ") + m.cmp(change.abs()), Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 13.sp,
                    color = if (change.signum() > 0) X.good else MaterialTheme.colorScheme.error)
            }
        }
        if (pts.size >= 2) {
            val line = X.blue
            val guide = X.muted
            val desc = "Net worth by month: " + pts.joinToString(", ") { monthName(it.month) + " " + L.fmt(it.value) }
            Canvas(Modifier.fillMaxWidth().height(110.dp).padding(top = 10.dp).semantics { contentDescription = desc }.pointerInput(pts.size) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun idx(x: Float) = Math.round(x / size.width * (pts.size - 1)).coerceIn(0, pts.size - 1)
                    at = idx(down.position.x)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        at = idx(c.position.x); c.consume()
                    }
                    at = -1
                }
            }) {
                val lo = pts.minOf { it.value.toDouble() }
                val hi = pts.maxOf { it.value.toDouble() }
                val span = (hi - lo).takeIf { it > 0 } ?: 1.0
                fun xy(i: Int) = Offset(size.width * i / (pts.size - 1), (size.height - 8f) - ((pts[i].value.toDouble() - lo) / span * (size.height - 16f)).toFloat())
                val path = Path().apply { moveTo(xy(0).x, xy(0).y); for (i in 1 until pts.size) lineTo(xy(i).x, xy(i).y) }
                val fill = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(fill, line.copy(alpha = 0.12f))
                drawPath(path, line, style = Stroke(2.dp.toPx()))
                val i = if (at >= 0) at else pts.size - 1
                if (at >= 0) drawLine(guide, Offset(xy(i).x, 0f), Offset(xy(i).x, size.height), 1.dp.toPx())
                drawCircle(line, 5.dp.toPx(), xy(i))
            }
            Row { Muted(monthName(pts.first().month).take(3) + " " + pts.first().month.substring(0, 4), Modifier.weight(1f), 12); Muted("Now", size = 12) }
        }
    }
}

@Composable
private fun Allocation(m: Model) {
    val L = m.L
    val parts = L.w.allocation().filter { it.value.signum() > 0 }
    if (parts.size < 2) return
    val total = parts.values.fold(BigDecimal.ZERO) { a, b -> a + b }
    val colors = mapOf("equity" to X.blue, "debt" to X.orange, "gold" to X.grey, "cash" to X.aqua)
    val names = mapOf("equity" to "Shares & funds", "debt" to "Deposits & PPF", "gold" to "Gold", "cash" to "Cash & bank")
    var pick by remember { mutableStateOf<String?>(null) }
    Card2 {
        Text("What you own", fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ring(parts.map { Slice(it.key, it.value.toDouble(), (colors[it.key] ?: X.grey).copy(alpha = if (pick == null || pick == it.key) 1f else 0.3f)) }, total.toDouble(), 120.dp, 15.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(m.cmp(pick?.let { parts[it] } ?: total), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    Muted(pick?.let { names[it] } ?: "in all", size = 12)
                }
            }
            Column(Modifier.padding(start = 16.dp)) {
                for ((k, v) in parts) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { pick = if (pick == k) null else k }.padding(vertical = 7.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Surface(Modifier.size(12.dp), color = colors[k] ?: X.grey, shape = MaterialTheme.shapes.extraSmall) {}
                    Text(names[k] ?: k, Modifier.weight(1f).padding(start = 10.dp), fontSize = 14.sp, fontWeight = if (pick == k) FontWeight.Medium else FontWeight.Normal)
                    Muted("${Math.round(v.toDouble() / total.toDouble() * 100)}%", size = 14)
                }
            }
        }
    }
}

/** One account: what it holds, the things you can do with it, and its latest entries. */
@Composable
private fun AccountSheet(m: Model, a: Ledger.Account, onOpen: (String) -> Unit = {}, onClose: () -> Unit) {
    val L = m.L
    var ask by remember { mutableStateOf<String?>(null) }
    val cls = a.cls()
    val fd = L.w.fd(a.name)?.takeIf { it.open() }
    val pots = remember(L) { potsIn(L, a.name) }
    val pot = isPot(a)
    val home = if (pot) homeOf(m, a.name) else ""
    Sheet(a.name, onClose) {
        Text(m.fmt(pots.fold(a.value) { s, p -> s + p.value }.abs()), fontSize = 34.sp, fontWeight = FontWeight.Light)
        Muted(when {
            pots.isNotEmpty() -> "In your bank: ${m.fmt(a.value)} free to use, and the rest set aside"
            pot -> "Set aside inside $home. It never leaves your bank account; Kharcha keeps it apart so it isn't counted as money to spend."
            cls == "owe" -> if (a.value.signum() < 0) "You owe this" else "Nothing owed"
            cls == "owed" -> "Owed to you"
            fd != null -> "FD at ${fd.rate.stripTrailingZeros().toPlainString()}% · matures ${dayLabel(fd.maturity)} at about ${m.cmp(L.w.maturityValue(fd))}"
            Wealth.INVEST.contains(cls) -> "You put in ${m.fmt(a.invested)}" + if (a.valuedOn.isNotEmpty()) " · valued ${dayLabel(a.valuedOn)}" else ""
            else -> "Balance from your entries"
        })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (fd != null) Button(onClick = { ask = "close" }) { Text("Close the FD") }
            else if (Wealth.INVEST.contains(cls)) Button(onClick = { ask = "value" }) { Text("Update value") }
            else if (pot) {
                Button(onClick = { m.draft = Draft(type = "transfer", from = home, to = a.name, note = "Set aside"); onClose() }) { Text("Set aside more") }
                if (a.value.signum() > 0) OutlinedButton(onClick = { m.draft = Draft(type = "transfer", from = a.name, to = home, amount = a.value, note = "Back to $home"); onClose() }) { Text("Move back") }
            }
            else if (cls == "cash" || a.type == "card") Button(onClick = { ask = "check" }) { Text("Check balance") }
            if (cls == "owed" && a.value.signum() > 0) Button(onClick = { m.draft = Draft(type = "transfer", from = a.name, to = incomeAccount(L), amount = a.value, note = "Paid back"); onClose() }) { Text("Got it back") }
            if (a.type == "loan" && a.value.signum() < 0) Button(onClick = { m.draft = Draft(type = "transfer", from = incomeAccount(L), to = a.name, amount = a.value.abs(), note = "Repayment"); onClose() }) { Text("Pay it back") }
            if (Wealth.INVEST.contains(cls) || (a.type == "savings" && !pot)) OutlinedButton(onClick = { m.draft = Draft(type = "transfer", from = incomeAccount(L), to = a.name); onClose() }) { Text("Add money") }
        }
        // the pots kept inside: tap one to set aside more or move it back
        for (p in pots) Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { onOpen(p.name) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(Icons.Rounded.Savings, 34.dp, X.aqua)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(p.name, fontSize = 15.sp)
                Muted("Set aside inside ${a.name}", size = 12)
            }
            Text(m.fmt(p.value), fontSize = 15.sp)
        }
        val txs = L.txs.filter { it.account == a.name || it.to == a.name }.sortedWith(compareByDescending<Ledger.Tx> { it.date }.thenByDescending { it.seq }).take(15)
        if (txs.isNotEmpty()) Muted("Latest entries", Modifier.padding(top = 6.dp), 13)
        for (t in txs) Row(Modifier.fillMaxWidth().clickable { m.draft = Draft(edit = t); onClose() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(txIcon(t), 34.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (t.type == "transfer" && t.description.isEmpty()) (if (t.to == a.name) "From ${t.account}" else "To ${t.to}") else t.title(), fontSize = 15.sp, maxLines = 1)
                Muted(dayLabel(t.date), size = 12)
            }
            val d = Wealth.delta(t, a.name)
            Text((if (d.signum() > 0) "+" else "−") + m.fmt(d.abs()), fontSize = 15.sp, color = if (d.signum() > 0) X.good else MaterialTheme.colorScheme.onSurface)
        }
    }
    when (ask) {
        "value" -> FormSheet("What is ${a.name} worth now?", listOf(Field("value", "Value today", "money")), intro = "Look it up in your fund or broker app. Kharcha adds anything you put in after today.",
            onClose = { ask = null }, validate = { if (money(it["value"]) == null) "Type the value." else null }) {
            m.queue("value", m.fields("account", a.name, "value", Ledger.plain(money(it["value"])!!)), "${a.name} worth ${L.fmt(money(it["value"])!!)}"); m.say("Value updated"); ask = null
        }
        "check" -> BalanceCheck(m, a) { ask = null }
        "close" -> FormSheet("Close ${a.name}", listOf(Field("to", "Where does the money go?", "pick", L.accountNames().filter { it != a.name }.map { it to it })),
            intro = "The interest is recorded as income and the money moves to the account you pick.", saveLabel = "Close the FD", onClose = { ask = null },
            validate = { if ((it["to"] ?: "").isEmpty()) "Pick an account." else null }) {
            m.queue("fd_close", m.fields("name", a.name, "to", it["to"]), "Close ${a.name} into ${it["to"]}"); m.say("FD closed"); ask = null; onClose()
        }
    }
}

@Composable
private fun AccountForm(m: Model, invest: Boolean, onClose: () -> Unit) {
    val L = m.L
    FormSheet(if (invest) "New investment" else "New account", listOf(
        Field("type", "What kind?", "pick", if (invest) INVEST_TYPES else MONEY_TYPES), Field("name", "Name", hint = if (invest) "Zerodha, PPF…" else "HDFC, Cash…"),
        Field("opening", if (invest) "What you've put in so far" else "Balance now", "money", hint = "0", help = if (invest) "" else "For a card or loan, type what you owe."),
        Field("value", "What it's worth today (optional)", "money", show = { invest })),
        mapOf("type" to if (invest) "mf" else "bank"), onClose = onClose,
        validate = { when { (it["name"] ?: "").isBlank() -> "Give it a name."; L.account(it["name"]!!) != null -> "You already have an account called ${L.account(it["name"]!!)!!.name}."; else -> null } }) { v ->
        val n = v["name"]!!.trim()
        var open = Ledger.parse(v["opening"] ?: "") ?: BigDecimal.ZERO
        if (v["type"] == "card" || v["type"] == "loan") open = open.abs().negate()
        Store.addOp(m.ctx, "account_add", m.fields("name", n, "type", v["type"], "opening", Ledger.plain(open)), "New account $n")
        money(v["value"])?.takeIf { invest }?.let { Store.addOp(m.ctx, "value", m.fields("account", n, "value", Ledger.plain(it)), "$n worth ${L.fmt(it)}") }
        m.changed(); m.say("Added $n"); onClose()
    }
}

@Composable
private fun FdForm(m: Model, onClose: () -> Unit) {
    val L = m.L
    val from = L.accountNames().map { it to it } + ("" to "Already set aside")
    FormSheet("New fixed deposit", listOf(Field("name", "Name", hint = "SBI FD"), Field("principal", "Amount deposited", "money"), Field("rate", "Interest rate, % a year", "money"),
        Field("start", "Started on", "date"), Field("maturity", "Matures on", "date"), Field("compounding", "Interest is added", "pick", listOf("quarterly" to "Quarterly", "monthly" to "Monthly", "yearly" to "Yearly", "simple" to "Simple")),
        Field("source", "Money came from", "pick", from)),
        mapOf("start" to m.today(), "maturity" to LocalDate.now().plusYears(1).toString(), "compounding" to "quarterly", "source" to (from.first().first)), onClose = onClose,
        validate = {
            when {
                (it["name"] ?: "").isBlank() -> "Give the FD a name."
                L.account(it["name"]!!) != null -> "You already have an account called ${L.account(it["name"]!!)!!.name}."
                money(it["principal"]) == null -> "Type the amount deposited."
                money(it["rate"]) == null -> "Type the interest rate."
                (it["maturity"] ?: "") <= (it["start"] ?: "") -> "It must mature after it starts."
                else -> null
            }
        }) { v ->
        val f = m.fields("name", v["name"]!!.trim(), "principal", Ledger.plain(money(v["principal"])!!), "rate", Ledger.plain(money(v["rate"])!!), "start", v["start"], "maturity", v["maturity"], "compounding", v["compounding"])
        if (!v["source"].isNullOrEmpty()) f.put("source", v["source"])
        m.queue("fd_save", f, "New FD ${v["name"]!!.trim()}"); m.say("FD added"); onClose()
    }
}

@Composable
internal fun RecForm(m: Model, edit: Wealth.Rec?, onClose: () -> Unit) {
    val L = m.L
    val names = L.accountNames().map { it to it }
    fun moves(v: Map<String, String>) = v["kind"] == "sip" || v["kind"] == "rd" || (v["kind"] == "emi" && !v["to"].isNullOrEmpty())
    FormSheet(edit?.name ?: "New regular payment", listOf(
        Field("kind", "What is it?", "pick", REC_KINDS), Field("name", "Name", hint = "Internet, Nifty SIP, Rent"), Field("amount", "Amount each time", "money"),
        Field("every", "How often", "pick", EVERY), Field("start", "Next (or first) date", "date"),
        Field("account", "Paid from", "pick", names, show = { it["kind"] != "income" }), Field("account", "Arrives in", "pick", names, show = { it["kind"] == "income" }),
        Field("to", "Goes into", "pick", names, show = { it["kind"] in listOf("sip", "rd", "emi") }, help = "For an EMI, pick the loan account if you track it; otherwise leave it."),
        Field("category", "Category", hint = "Bills", show = { !moves(it) })),
        if (edit != null) mapOf("kind" to edit.kind, "name" to edit.name, "amount" to Ledger.plain(edit.amount), "every" to edit.every, "start" to (L.w.nextDue(edit, LocalDate.now())?.toString() ?: edit.start),
            "account" to edit.account, "to" to edit.to, "category" to edit.category)
        else mapOf("kind" to "bill", "every" to "monthly", "start" to m.today(), "account" to (names.firstOrNull()?.first ?: "")),
        deleteLabel = if (edit != null) "Stop this payment" else null, onDelete = { m.drop("recur_remove", "Stop ${edit!!.name}", edit.id, edit.opId); onClose() }, onClose = onClose,
        validate = {
            when {
                (it["name"] ?: "").isBlank() -> "Give it a name."
                money(it["amount"]) == null -> "Type the amount."
                (it["account"] ?: "").isEmpty() -> "Pick the account."
                (it["kind"] == "sip" || it["kind"] == "rd") && (it["to"] ?: "").isEmpty() -> "Pick where the money goes."
                moves(it) && it["to"] == it["account"] -> "From and to are the same account."
                !moves(it) && (it["category"] ?: "").isBlank() -> "Type a category."
                else -> null
            }
        }) { v ->
        val transfer = moves(v)
        val same = edit != null && v["start"] == (L.w.nextDue(edit, LocalDate.now())?.toString() ?: edit.start)
        val f = m.fields("name", v["name"]!!.trim(), "amount", Ledger.plain(money(v["amount"])!!), "every", v["every"], "account", v["account"], "to", if (transfer) v["to"] else "",
            "type", if (transfer) "transfer" else if (v["kind"] == "income") "income" else "expense", "category", if (transfer) "" else L.matchCategory(v["category"]!!), "kind", v["kind"], "end", edit?.end ?: "",
            "start", if (same) edit!!.start else v["start"], "day", if (same) edit!!.day.toString() else LocalDate.parse(v["start"]).dayOfMonth.toString())
        m.put("recur_save", f, v["name"]!!.trim(), edit?.id, edit?.opId); m.say("Saved"); onClose()
    }
}

@Composable
internal fun PolicyForm(m: Model, edit: Wealth.Policy?, type: String, onClose: () -> Unit) {
    FormSheet(edit?.name ?: "Insurance policy", listOf(Field("type", "What kind?", "pick", POLICY_TYPES), Field("name", "Name", hint = "Family health plan"),
        Field("cover", "Cover (sum insured)", "money"), Field("premium", "Premium (optional)", "money"), Field("every", "Paid", "pick", EVERY),
        Field("renews", "Renews on", "date"), Field("insurer", "Insurer (optional)"), Field("members", "Who it covers (optional)")),
        if (edit != null) mapOf("type" to edit.type, "name" to edit.name, "cover" to Ledger.plain(edit.cover), "premium" to (if (edit.premium.signum() > 0) Ledger.plain(edit.premium) else ""),
            "every" to edit.every, "renews" to edit.renews, "insurer" to edit.insurer, "members" to edit.members)
        else mapOf("type" to type, "every" to "yearly", "name" to if (type == "term") "Term plan" else if (type == "health") "Health insurance" else ""),
        deleteLabel = if (edit != null) "Remove this policy" else null, onDelete = { m.drop("policy_remove", "Remove ${edit!!.name}", edit.id, edit.opId); onClose() }, onClose = onClose,
        validate = { when { (it["name"] ?: "").isBlank() -> "Give the policy a name."; money(it["cover"]) == null -> "Type the cover amount."; else -> null } }) { v ->
        m.put("policy_save", m.fields("name", v["name"]!!.trim(), "type", v["type"], "insurer", (v["insurer"] ?: "").trim(), "number", edit?.number ?: "", "cover", Ledger.plain(money(v["cover"])!!),
            "premium", money(v["premium"])?.let { Ledger.plain(it) } ?: "", "every", v["every"], "renews", v["renews"] ?: "", "account", "", "members", (v["members"] ?: "").trim()),
            "Policy " + v["name"]!!.trim(), edit?.id, edit?.opId)
        m.say("Policy saved"); onClose()
    }
}

/** "I lent Ravi ₹100" as one step: Kharcha keeps the account behind it and closes it when it's settled. */
@Composable
private fun LentForm(m: Model, lent: Boolean, onClose: () -> Unit) {
    val L = m.L
    val names = L.accountNames().filter { L.account(it)?.cls() == "cash" }.map { it to it }
    FormSheet(if (lent) "Money you lent" else "Money you borrowed", listOf(Field("who", if (lent) "Who did you lend to?" else "Who lent it to you?", hint = "Ravi"),
        Field("amount", "How much", "money"), Field("account", if (lent) "Paid from" else "Received in", "pick", names), Field("date", "When", "date")),
        mapOf("account" to (names.firstOrNull()?.first ?: ""), "date" to m.today()),
        intro = if (lent) "It shows under \"Owed to you\" until you mark it paid back." else "It shows under \"You owe\" until you pay it back.", onClose = onClose,
        validate = { when { (it["who"] ?: "").isBlank() -> "Type a name."; money(it["amount"]) == null -> "Type the amount."; (it["account"] ?: "").isEmpty() -> "Pick an account."; else -> null } }) { v ->
        val who = v["who"]!!.trim()
        val name = (if (lent) "Lent " else "Borrowed ") + who
        val amt = Ledger.plain(money(v["amount"])!!)
        if (L.account(name) == null) Store.addOp(m.ctx, "account_add", m.fields("name", name, "type", if (lent) "receivable" else "loan", "opening", "0"), "New account $name")
        val acct = L.account(name)?.name ?: name
        Store.addOp(m.ctx, "add", m.fields("type", "transfer", "amount", amt, "account", if (lent) v["account"] else acct, "to", if (lent) acct else v["account"],
            "category", "", "description", name, "date", v["date"]), name)
        m.changed(); m.say(if (lent) "$who owes you ${L.fmt(money(v["amount"])!!)}" else "You owe $who ${L.fmt(money(v["amount"])!!)}"); onClose()
    }
}
