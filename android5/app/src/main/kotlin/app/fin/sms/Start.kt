@file:OptIn(ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.LocalDate

@Composable
internal fun Welcome(m: Model) {
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
        Avatar(Icons.Rounded.AccountBalanceWallet, 64.dp, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
        Text("Kharcha", Modifier.padding(top = 20.dp), fontSize = 34.sp, fontWeight = FontWeight.Medium)
        Text("Add what you earn and spend. Kharcha tells you what's safe to spend today and what to do with the rest, step by step.",
            Modifier.padding(top = 8.dp), fontSize = 17.sp, lineHeight = 25.sp)
        Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Point(Icons.Rounded.Lock, "Everything stays on this phone. No account, no ads, nothing sent anywhere.")
            Point(Icons.Rounded.Flag, "A plan with fixed rules: emergency fund, insurance, then investing.")
            Point(Icons.Rounded.Bolt, "An entry takes about five seconds.")
        }
        Button(onClick = { Store.prefs(m.ctx).edit().putString("seen_version", VERSION).apply(); Store.setMode(m.ctx, "phone"); Local.commit(m.ctx); m.reload() }, Modifier.fillMaxWidth().height(54.dp), shape = MaterialTheme.shapes.medium) { Text("Start", fontSize = 17.sp) }
        OutlinedButton(onClick = { Sample.load(m) }, Modifier.fillMaxWidth().padding(top = 10.dp).height(54.dp), shape = MaterialTheme.shapes.medium) { Text("Explore with sample data", fontSize = 16.sp) }
        if (Flavor.LAPTOP) TextButton(onClick = { Store.setMode(m.ctx, "laptop"); m.reload() }, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("I use fin.py on my laptop") }
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Text(text, Modifier.padding(start = 14.dp), fontSize = 15.sp, lineHeight = 21.sp)
}

@Composable
internal fun Connect(m: Model) {
    var address by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val h = remember { Handler(Looper.getMainLooper()) }
    BackHandler { Store.setMode(m.ctx, ""); m.reload() }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        IconButton(onClick = { Store.setMode(m.ctx, ""); m.reload() }) { Icon(Icons.Rounded.ArrowBack, "Back") }
        Text("Connect to your laptop", fontSize = 26.sp, fontWeight = FontWeight.Medium)
        Text("On the laptop, run  python3 fin.py serve  and keep it open. Be on the same Wi-Fi. It shows an address and a PIN.", fontSize = 15.sp, lineHeight = 22.sp)
        OutlinedTextField(pin, { pin = it.filter { c -> c.isDigit() }.take(8); error = "" }, Modifier.fillMaxWidth(), label = { Text("PIN") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), shape = MaterialTheme.shapes.medium)
        OutlinedTextField(address, { address = it.trim(); error = "" }, Modifier.fillMaxWidth(), label = { Text("Laptop address (optional)") }, placeholder = { Text("192.168.1.20:8000") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), shape = MaterialTheme.shapes.medium,
            supportingText = { Text("Leave empty and Kharcha looks for it on this Wi-Fi.") })
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        Button(enabled = !busy, onClick = {
            if (pin.isEmpty()) { error = "Type the PIN the laptop shows."; return@Button }
            busy = true; error = ""
            val typed = address
            Thread {
                val server = typed.ifEmpty { Api.findLaptop(m.ctx) }
                val err = if (server == null) "Couldn't find your laptop on this Wi-Fi. Check fin.py serve is running, or type its address."
                else Api.pair(m.ctx, server, pin, Build.MANUFACTURER + " " + Build.MODEL)
                if (err == null) Api.sync(m.ctx, true, false)
                h.post {
                    busy = false
                    if (err != null) error = err
                    else {      // just connected: nothing is "new" yet, so no update note
                        Store.prefs(m.ctx).edit().putString("seen_version", VERSION).apply()
                        m.reload(); SyncJob.schedulePeriodic(m.ctx)
                    }
                }
            }.start()
        }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = MaterialTheme.shapes.medium) { Text(if (busy) "Connecting…" else "Connect", fontSize = 17.sp) }
    }
}

/** Three questions, about a minute. Everything else is asked later, when the plan reaches it. */
@Composable
internal fun FirstRun(m: Model) {
    var page by remember { mutableStateOf(0) }
    var income by remember { mutableStateOf("") }
    var costs by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf("Bank") }
    var balance by remember { mutableStateOf("") }
    var cash by remember { mutableStateOf("") }
    var card by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    BackHandler(page > 0) { page--; error = "" }

    fun finish() {
        if (bank.isBlank()) { error = "Give your bank account a name."; return }
        val c = m.ctx
        Store.addOp(c, "account_add", m.fields("name", bank.trim(), "type", "bank", "opening", Ledger.plain(Ledger.parse(balance) ?: BigDecimal.ZERO)), "New account " + bank.trim())
        money(cash)?.let { Store.addOp(c, "account_add", m.fields("name", "Cash", "type", "cash", "opening", Ledger.plain(it)), "New account Cash") }
        money(card)?.let { Store.addOp(c, "account_add", m.fields("name", "Credit card", "type", "card", "opening", Ledger.plain(it.negate())), "New account Credit card") }
        val f = org.json.JSONObject()
        money(income)?.let { f.put("income", Ledger.plain(it)) }
        money(costs)?.let { f.put("costs", Ledger.plain(it)) }
        if (f.length() > 0) Store.addOp(c, "plan_save", f, "Your plan")
        m.changed()
        m.say("You're set. Tap + whenever you spend.")
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("Question ${page + 1} of 3", Modifier.weight(1f))
            if (page < 2) TextButton(onClick = { page++; error = "" }) { Text("Skip") }
        }
        LinearProgressIndicator(progress = { (page + 1) / 3f }, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 24.dp))
        AnimatedContent(page, Modifier.weight(1f), transitionSpec = { (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { if (targetState > initialState) it / 6 else -it / 6 }) togetherWith fadeOut(tween(100)) }, label = "q") { pg ->
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (pg) {
                    0 -> {
                        Ask(Icons.Rounded.Work, "What do you take home each month?", "After tax, what lands in your account. A rough figure is fine, and you can change it later.")
                        Num(income, "Monthly take-home") { income = it }
                    }
                    1 -> {
                        Ask(Icons.Rounded.ShoppingCart, "What does a normal month cost you?", "Rent, food, travel, bills, everything. If you're not sure, skip this: Kharcha works it out from your entries.")
                        Num(costs, "A normal month's costs") { costs = it }
                        val i = money(income); val c = money(costs)
                        if (i != null && c != null) Muted(if (i > c) "That leaves about ${m.L.fmt(i - c)} a month to save." else "That's all of your income. Kharcha will help you find room.")
                    }
                    else -> {
                        Ask(Icons.Rounded.AccountBalance, "Where is your money right now?", "So what Kharcha says is safe to spend matches what you really have.")
                        OutlinedTextField(bank, { bank = it; error = "" }, Modifier.fillMaxWidth(), label = { Text("Your main bank account") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                        Num(balance, "Its balance now") { balance = it }
                        Num(cash, "Cash in hand (optional)") { cash = it }
                        Num(card, "Unpaid credit card bill (optional)") { card = it }
                    }
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            }
        }
        Button(onClick = { if (page < 2) { page++; error = "" } else finish() }, Modifier.fillMaxWidth().height(54.dp), shape = MaterialTheme.shapes.medium) {
            Text(if (page < 2) "Next" else "Show my day", fontSize = 17.sp)
        }
    }
}

@Composable
private fun Ask(icon: ImageVector, title: String, body: String) {
    Avatar(icon, 52.dp, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Medium, lineHeight = 30.sp)
    Text(body, fontSize = 15.sp, lineHeight = 22.sp, color = X.muted)
}

@Composable
private fun Num(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(value, { onChange(it.filter { c -> c.isDigit() || c == '.' }) }, Modifier.fillMaxWidth(),
    label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))

/** Made-up finances to look around with, before typing anything real. */
internal object Sample {
    fun on(m: Model) = Store.prefs(m.ctx).getBoolean("sample", false)

    fun load(m: Model) {
        val c = m.ctx
        Store.setMode(c, "phone"); Local.commit(c)
        fun op(kind: String, vararg kv: Any?) = Store.addOp(c, kind, m.fields(*kv), "Sample")
        op("account_add", "name", "Bank", "type", "bank", "opening", "21000")
        op("account_add", "name", "Cash", "type", "cash", "opening", "1500")
        op("account_add", "name", "Emergency fund", "type", "savings", "opening", "30000")
        op("account_add", "name", "Index fund", "type", "mf", "opening", "12000")
        val today = LocalDate.now()
        fun add(d: LocalDate, type: String, amount: Int, cat: String, desc: String, from: String = "Bank", to: String = "") {
            if (!d.isAfter(today)) op("add", "type", type, "amount", amount.toString(), "account", from, "to", to, "category", cat, "description", desc, "date", d.toString())
        }
        for (back in 2 downTo 0) {
            val first = today.withDayOfMonth(1).minusMonths(back.toLong())
            fun day(n: Int) = first.withDayOfMonth(minOf(n, first.lengthOfMonth()))
            add(day(1), "income", 58000, "Salary", "Salary")
            add(day(2), "transfer", 8000, "", "Emergency fund", "Bank", "Emergency fund")
            add(day(3), "expense", 15000, "Rent", "Rent")
            add(day(5), "expense", 1199, "Internet", "Internet")
            add(day(7), "transfer", 3000, "", "Nifty SIP", "Bank", "Index fund")
            for ((i, n) in listOf(6, 13, 20, 27).withIndex()) add(day(n), "expense", 2100 + i * 130 + back * 90, "Groceries", "Groceries")
            for (n in 1..first.lengthOfMonth()) {
                if (n % 2 == 0) add(day(n), "expense", 180 + (n * 37 + back * 11) % 240, "Food", if (n % 4 == 0) "Lunch" else "Dinner")
                if (n % 7 != 0 && n % 7 != 6) add(day(n), "expense", 60, "Travel", "Metro", "Cash")
                if (n % 9 == 0) add(day(n), "transfer", 1500, "", "ATM", "Bank", "Cash")
            }
            add(day(15), "expense", 900 + back * 250, "Fun", "Movie night")
            add(day(22), "expense", 1400 + back * 300, "Shopping", "Clothes")
        }
        op("value", "account", "Index fund", "value", "22400")
        op("budget", "category", "Food", "amount", "3500")
        op("plan_save", "income", "58000", "costs", "40000", "save", "20%", "family", "2", "emergency", "Emergency fund")
        op("policy_save", "name", "Health insurance", "type", "health", "insurer", "", "number", "", "cover", "500000", "premium", "9000", "every", "yearly",
            "renews", today.plusDays(40).toString(), "account", "", "members", "")
        fun next(n: Int) = (if (today.dayOfMonth <= n) today else today.plusMonths(1)).let { it.withDayOfMonth(minOf(n, it.lengthOfMonth())) }.toString()
        op("recur_save", "name", "Internet", "amount", "1199", "every", "monthly", "account", "Bank", "to", "", "type", "expense", "category", "Internet", "kind", "bill", "end", "", "start", next(5), "day", "5")
        op("recur_save", "name", "Nifty SIP", "amount", "3000", "every", "monthly", "account", "Bank", "to", "Index fund", "type", "transfer", "category", "", "kind", "sip", "end", "", "start", next(7), "day", "7")
        op("goal_save", "kind", "goal", "name", "Scooter", "target", "120000", "date", today.plusMonths(10).toString().substring(0, 7), "accounts", "", "inflation", "", "ret", "")
        Local.commit(c)
        Store.prefs(c).edit().putBoolean("sample", true).putBoolean("milestones_init", false).putString("seen_version", VERSION).apply()
        m.reload()
    }

    fun leave(m: Model) {
        Store.wipeFinances(m.ctx)
        Store.setMode(m.ctx, "")
        Store.prefs(m.ctx).edit().remove("sample").remove("trash").remove("milestones").remove("milestones_init").remove("norepeat").remove("nudged").apply()
        m.tab = 0
        m.reload()
    }
}
