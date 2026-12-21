@file:OptIn(ExperimentalMaterial3Api::class)
package app.fin.sms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The last time an account was checked against the bank app: the day, what the bank showed (if known),
 *  and the newest saved entry then. Kept on the phone. */
internal class Checked(val date: String, val real: BigDecimal?, val last: Long)

private fun idNum(t: Ledger.Tx): Long = if (t.pending()) Long.MAX_VALUE else t.id.toLongOrNull() ?: 0L

private fun checks(m: Model): JSONObject =
    try { JSONObject(Store.prefs(m.ctx).getString("checks", "{}") ?: "{}") } catch (e: JSONException) { JSONObject() }

internal fun lastCheck(m: Model, name: String): Checked? {
    checks(m).optJSONObject(name)?.let { return Checked(it.optString("date"), Ledger.parse(it.optString("real")), it.optLong("last")) }
    // before this phone kept them: the last balance fix on the account counts as a check
    val fix = m.L.txs.filter { it.account == name && !it.pending() && it.category.equals("Adjustment", true) }.maxByOrNull { idNum(it) } ?: return null
    return Checked(fix.date, null, idNum(fix))
}

private fun saveCheck(m: Model, name: String, real: BigDecimal) {
    val last = m.L.txs.filter { !it.pending() }.maxOfOrNull { idNum(it) } ?: 0L
    val all = checks(m).put(name, JSONObject().put("date", m.today()).put("real", Ledger.plain(real)).put("last", last))
    Store.prefs(m.ctx).edit().putString("checks", all.toString()).apply()
}

/** Entries that changed the account (or a pot inside it) since the last check, newest first, with what each did to it. */
internal fun sinceCheck(L: Ledger, group: Set<String>, c: Checked?): List<Pair<Ledger.Tx, BigDecimal>> {
    val from = c?.date ?: LocalDate.now().minusDays(14).toString()
    return L.txs.filter { t ->
        val after = if (c == null) t.date >= from else t.pending() || idNum(t) > c.last || t.date > c.date
        after && !(c != null && t.description == "Balance check" && t.date <= c.date)
    }.map { t -> t to group.fold(BigDecimal.ZERO) { a, n -> a + Wealth.delta(t, n) } }.filter { it.second.signum() != 0 }
}

/** The bank account most worth checking now: one with entries, not checked against the bank app for a week. */
internal fun checkDue(m: Model): Ledger.Account? {
    val L = m.L
    val week = LocalDate.now().minusDays(7).toString()
    return L.accounts.filter { !it.closed && it.type.equals("bank", true) }
        .filter { a -> L.txs.any { (it.account == a.name || it.to == a.name) && it.date <= week } }
        .filter { a -> (lastCheck(m, a.name)?.date ?: "") <= week }
        .maxByOrNull { a -> L.txs.count { it.account == a.name || it.to == a.name } }
}

internal fun daysAgo(iso: String): Long = try { ChronoUnit.DAYS.between(LocalDate.parse(iso), LocalDate.now()) } catch (e: RuntimeException) { 0L }

/**
 * Does Kharcha match the bank app? Type the balance it shows: a match is noted, a difference comes with what it
 * could be, the entries since the last check with the balance after each (to hold against the bank's statement),
 * and a one-tap balance fix if you'd rather not look.
 */
@Composable
internal fun BalanceCheck(m: Model, a: Ledger.Account, onClose: () -> Unit) {
    val L = m.L
    val card = a.type.equals("card", true)
    val homes = remember(L) { potHomes(L) }
    val pots = remember(L) { potsIn(L, a.name, homes) }
    val expected = remember(L) { inBank(L, a, homes) }
    val shown = if (card) expected.negate() else expected
    val c = remember(L) { lastCheck(m, a.name) }
    val since = remember(L) { sinceCheck(L, setOf(a.name) + pots.map { it.name }, c) }
    var text by remember { mutableStateOf("") }
    val typed = Ledger.parse(text.replace(",", "").trim())
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Sheet("Check ${a.name}", onClose) {
        Muted(if (card) "Open your card's app and type what it says you owe now." else "Open your bank app and type the balance it shows now.")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, shape = MaterialTheme.shapes.medium,
            label = { Text(if (card) "The card says you owe" else "Your bank app shows") }, prefix = { Text(L.currency) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("Kharcha has", Modifier.weight(1f), 15)
            Text(m.fmt(shown), fontSize = 17.sp, fontWeight = FontWeight.Medium)
        }
        if (pots.isNotEmpty()) Muted("${m.fmt(a.value)} free to use, and ${m.fmt(pots.fold(BigDecimal.ZERO) { s, p -> s + p.value })} set aside inside it for " +
                pots.joinToString(", ") { it.name } + ".", size = 13)
        if (typed != null) {
            val real = if (card) typed.negate() else typed
            val diff = real - expected                 // above zero: the bank has more than Kharcha
            if (diff.signum() == 0) {
                Surface(color = X.good.copy(alpha = 0.12f), shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = X.good)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("It matches", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                            Muted("Kharcha and your ${if (card) "card" else "bank"} agree to the paisa.", size = 14)
                        }
                    }
                }
                Button(onClick = { saveCheck(m, a.name, real); m.say("${a.name} checked: it matches"); onClose() }, Modifier.fillMaxWidth().height(50.dp),
                    shape = MaterialTheme.shapes.medium) { Text("Done") }
            } else {
                val more = diff.signum() > 0          // the real account is better off than Kharcha thinks (a card: owes less)
                Surface(color = X.warn.copy(alpha = 0.14f), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(when {
                            card && more -> "The card says you owe ${m.fmt(diff.abs())} less than Kharcha has"
                            card -> "The card says you owe ${m.fmt(diff.abs())} more than Kharcha has"
                            more -> "Your bank has ${m.fmt(diff.abs())} more than Kharcha"
                            else -> "Your bank has ${m.fmt(diff.abs())} less than Kharcha"
                        }, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        val same = since.filter { it.second.abs().compareTo(diff.abs()) == 0 }
                        if (same.isNotEmpty()) Muted("That's exactly ${same.joinToString(" or ") { "\"" + it.first.title() + "\" (" + dayLabel(it.first.date) + ")" }}. " +
                                "Was it added twice, or paid another way?", Modifier.padding(top = 4.dp), 14)
                    }
                }
                Text("What it could be", fontWeight = FontWeight.Medium, fontSize = 15.sp)
                val hints = if (more) listOf(
                    "Money that came in and isn't added: a refund, cashback, interest, or someone paying you back.",
                    "A payment added here that was really paid another way: in cash, or a friend paid.",
                    "A payment added twice.")
                else listOf(
                    "A payment that isn't added yet. Small ones like tea or a ride are the easiest to miss.",
                    "A bank charge, like an SMS, card or ATM fee.",
                    "Money that came in added twice, or added to this account by mistake.")
                for (h in hints) Row { Text("•", Modifier.width(18.dp), color = X.muted); Text(h, fontSize = 15.sp, lineHeight = 21.sp) }
                Button(onClick = {
                    m.queue("add", m.fields("type", if (diff.signum() > 0) "income" else "expense", "amount", Ledger.plain(diff.abs()), "account", a.name, "to", "",
                        "category", L.matchCategory("Adjustment"), "description", "Balance check", "date", m.today()), "Balance check ${a.name}")
                    saveCheck(m, a.name, real)
                    m.say("${a.name} now matches: ${L.fmt(typed)}"); onClose()
                }, Modifier.fillMaxWidth().height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Add a ${L.fmt(diff.abs())} balance fix") }
                OutlinedButton(onClick = onClose, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) { Text("I'll look for it first") }
            }
        }
        // ---- what changed since the last check, with the balance after each, to hold against the bank's statement
        Text(if (c != null) "Since your last check, " + dayLabel(c.date).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it } +
                (c.real?.let { " (" + m.fmt(if (card) it.negate() else it) + ")" } ?: "") else "The last two weeks",
            Modifier.padding(top = 8.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp)
        if (since.isEmpty()) Muted("Nothing has changed it since then.")
        var run = expected
        for ((t, d) in since) {
            val after = run
            run -= d
            Row(Modifier.fillMaxWidth().clickable { m.draft = Draft(edit = t); onClose() }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(txIcon(t), 34.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(t.title(), fontSize = 15.sp, maxLines = 1)
                    Muted(dayLabel(t.date) + if (t.pending()) " · not synced" else "", size = 12)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text((if (d.signum() > 0) "+" else "−") + m.fmt(d.abs()), fontSize = 15.sp, color = if (d.signum() > 0) X.good else MaterialTheme.colorScheme.onSurface)
                    Muted("then " + m.fmt(if (card) after.negate() else after), size = 12)
                }
            }
        }
        if (since.isNotEmpty()) Muted("Tap an entry to fix it. \"Then\" is the balance just after it, as on your bank statement.", size = 12)
    }
}
