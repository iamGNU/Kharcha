@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
package app.fin.sms

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** One ride of a trip: what it costs, how it's paid, and its note. */
internal class Leg(val amount: BigDecimal, val account: String, val category: String, val note: String)

/** The rides you take together, like home to office, added with one tap. */
internal class Trip(val name: String, val legs: List<Leg>) {
    val total: BigDecimal get() = legs.fold(BigDecimal.ZERO) { a, l -> a + l.amount }
}

/** Trips are kept on the phone: they're a shortcut for adding entries, not part of your finances. */
internal object Trips {
    fun all(c: Context): List<Trip> = try {
        val a = JSONArray(Store.prefs(c).getString("trips", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val legs = o.optJSONArray("legs") ?: JSONArray()
            Trip(o.optString("name"), (0 until legs.length()).mapNotNull { j ->
                val l = legs.optJSONObject(j) ?: return@mapNotNull null
                Ledger.parse(l.optString("amount"))?.let { Leg(it, l.optString("account"), l.optString("category"), l.optString("note")) }
            }).takeIf { it.name.isNotBlank() && it.legs.isNotEmpty() }
        }
    } catch (e: JSONException) { emptyList() }

    fun save(c: Context, trips: List<Trip>) {
        val a = JSONArray()
        for (t in trips) a.put(JSONObject().put("name", t.name).put("legs", JSONArray().apply {
            for (l in t.legs) put(JSONObject().put("amount", Ledger.plain(l.amount)).put("account", l.account).put("category", l.category).put("note", l.note))
        }))
        Store.prefs(c).edit().putString("trips", a.toString()).apply()
    }
}

/** Getting about: commute and travel entries, the ones a trip is made of. */
internal fun isRide(t: Ledger.Tx): Boolean = t.type == "expense" &&
        t.category.lowercase(Locale.ROOT).let { it.startsWith("commute") || it.startsWith("travel") || it.startsWith("transport") }

/** Recent days with rides, newest first. */
internal fun rideDays(L: Ledger): List<Pair<String, List<Ledger.Tx>>> {
    val since = LocalDate.now().minusDays(21).toString()
    return L.txs.filter { isRide(it) && it.date >= since }.groupBy { it.date }.entries.sortedByDescending { it.key }.take(10)
        .map { e -> e.key to e.value.sortedBy { it.seq }.sortedBy { it.id.toLongOrNull() ?: Long.MAX_VALUE } }
}

/** Saved trips, what getting about costs this month, and a new trip made from a day's rides. */
@Composable
internal fun TripSheet(m: Model, onClose: () -> Unit) {
    val L = m.L
    var trips by remember { mutableStateOf(Trips.all(m.ctx)) }
    val days = remember(L) { rideDays(L) }
    var name by remember { mutableStateOf("") }
    var day by remember { mutableStateOf(days.firstOrNull()?.first ?: "") }
    val off = remember { mutableStateListOf<Ledger.Tx>() }
    Sheet("Trips", onClose) {
        Muted("A trip is the rides you take together, like home to office. Save it once, then add all its rides with one tap.")
        // ---- what commuting costs, so it's easy to weigh up a bus pass or a scooter
        val ym = YearMonth.now()
        val commute = L.month(ym.toString()).spentBy.entries.filter { it.key.lowercase(Locale.ROOT).startsWith("commute") }
            .fold(BigDecimal.ZERO) { a, e -> a + e.value }
        if (commute.signum() > 0) Surface(color = X.soft, shape = MaterialTheme.shapes.medium) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(Icons.Rounded.Commute, 36.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Commute in ${monthName(ym.toString())}: ${m.fmt(commute)}", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    val pace = commute.toDouble() / LocalDate.now().dayOfMonth * ym.lengthOfMonth()
                    if (LocalDate.now().dayOfMonth >= 7) Muted("About ${m.cmp(pace)} a month at this pace", size = 13)
                }
            }
        }
        if (trips.isNotEmpty()) Text("Your trips", fontWeight = FontWeight.Medium, fontSize = 15.sp)
        for (t in trips) Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(Icons.Rounded.Commute, 36.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("${t.name} · ${m.fmt(t.total)}", fontSize = 15.sp)
                Muted(t.legs.joinToString(" + ") { it.note.ifEmpty { it.category } + " " + m.fmt(it.amount) }, size = 13)
            }
            IconButton(onClick = { trips = trips - t; Trips.save(m.ctx, trips); m.say("Removed ${t.name}") }) {
                Icon(Icons.Rounded.DeleteOutline, "Remove ${t.name}", tint = X.muted)
            }
        }
        Text("New trip", Modifier.padding(top = 6.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp)
        if (days.isEmpty()) { Muted("Add your rides as usual entries first (Commute or Travel). Then make a trip from them here."); return@Sheet }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.medium,
            label = { Text("Name it") }, placeholder = { Text("To office") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        Muted("Pick a day you made this trip", size = 13)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((d, rides) in days) FilterChip(day == d, { day = d; off.clear() },
                { Text(dayLabel(d) + " · " + m.fmt(rides.fold(BigDecimal.ZERO) { a, t -> a + t.amount })) })
        }
        val rides = days.firstOrNull { it.first == day }?.second ?: emptyList()
        Muted("Untick the rides that aren't part of it", size = 13)
        for (t in rides) Row(Modifier.fillMaxWidth().clickable { if (off.contains(t)) off.remove(t) else off.add(t) }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(!off.contains(t), { if (it) off.remove(t) else off.add(t) })
            Text(t.title(), Modifier.weight(1f), fontSize = 15.sp, maxLines = 1)
            Muted(t.account + " · ", size = 13)
            Text(m.fmt(t.amount), fontSize = 15.sp)
        }
        val legs = rides.filter { !off.contains(it) }
        Button(onClick = {
            val n = name.trim()
            trips = trips.filter { !it.name.equals(n, true) } + Trip(n, legs.map { Leg(it.amount, it.account, it.category, it.description) })
            Trips.save(m.ctx, trips)
            m.say("Saved $n · ${L.fmt(legs.fold(BigDecimal.ZERO) { a, t -> a + t.amount })}")
            name = ""; off.clear()
        }, Modifier.fillMaxWidth().height(50.dp), enabled = name.isNotBlank() && legs.isNotEmpty(), shape = MaterialTheme.shapes.medium) {
            Text(if (legs.isEmpty()) "Save trip" else "Save trip · ${m.fmt(legs.fold(BigDecimal.ZERO) { a, t -> a + t.amount })}")
        }
    }
}
