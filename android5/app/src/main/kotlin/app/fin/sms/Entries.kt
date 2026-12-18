@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

@Composable
internal fun Entries(m: Model) {
    val L = m.L
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(LocalDate.now().toString().substring(0, 7)) }
    var budgetFor by remember { mutableStateOf<String?>(null) }
    val q = query.trim().lowercase(Locale.ROOT)
    val list = remember(L, q, kind, cat) {
        L.txs.filter { t ->
            (kind.isEmpty() || t.type == kind) && (cat == null || (t.type == "expense" && t.category.equals(cat, true))) &&
                    (q.isEmpty() || listOf(t.description, t.category, t.account, t.to, Ledger.plain(t.amount)).any { it.lowercase(Locale.ROOT).contains(q) })
        }.sortedWith(compareByDescending<Ledger.Tx> { it.date }.thenByDescending { it.seq })
    }
    val days = remember(list) { list.groupBy { it.date } }
    Column(Modifier.fillMaxSize()) {
        Header("Entries") {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, "Search", tint = X.muted) }
        }
        AnimatedVisibility(searching) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), singleLine = true,
                placeholder = { Text("Search name, category, account or amount") }, shape = MaterialTheme.shapes.medium)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, label) in listOf("" to "All", "expense" to "Spent", "income" to "Received", "transfer" to "Moved"))
                FilterChip(kind == k && cat == null, { kind = k; cat = null }, { Text(label) })
            cat?.let { c -> InputChip(true, { cat = null }, { Text(c) }, trailingIcon = { Icon(Icons.Rounded.Close, "Clear $c", Modifier.size(16.dp)) }) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (L.loaded && q.isEmpty() && cat == null) item(key = "insights") {
                Insights(m, month, open, onToggle = { open = !open }, onMonth = { month = it }, onCategory = { cat = it; kind = ""; open = false }, onBudget = { budgetFor = it })
            }
            if (list.isEmpty()) item { Muted(if (L.txs.isEmpty()) "No entries yet. Tap + to add your first." else "Nothing matches.", Modifier.padding(20.dp), 15) }
            for ((day, txs) in days) {
                stickyHeader(key = "d$day") {
                    val spent = txs.filter { it.type == "expense" }.fold(BigDecimal.ZERO) { a, t -> a + t.amount }
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(dayLabel(day), Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = X.muted)
                        if (spent.signum() > 0) Muted("Spent " + m.fmt(spent), size = 13)
                    }
                }
                items(txs, key = { (it.opId ?: it.id) + "|" + it.seq }) { t ->
                    // not rememberSwipeToDismissBoxState(): that one is saved per row, so a row brought back by Undo came back
                    // still swiped away and was deleted again at once
                    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
                    val st = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
                    LaunchedEffect(st.currentValue) { if (st.currentValue == SwipeToDismissBoxValue.EndToStart) m.delete(t) }
                    SwipeToDismissBox(st, enableDismissFromStartToEnd = false, modifier = Modifier.animateItem(), backgroundContent = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                        }
                    }) { Box(Modifier.background(MaterialTheme.colorScheme.background)) { TxRow(m, t) { m.draft = Draft(edit = t) } } }
                }
            }
        }
    }
    budgetFor?.let { c ->
        val now = L.budgets[c]
        FormSheet("Budget for $c", listOf(Field("amount", "Most to spend on $c each month", "money")), mapOf("amount" to (now?.let { Ledger.plain(it) } ?: "")),
            intro = "Kharcha warns you at 80%, before the budget is gone.", deleteLabel = if (now != null) "Remove this budget" else null,
            onDelete = { m.queue("budget", m.fields("category", c, "amount", "0"), "Remove budget for $c"); budgetFor = null }, onClose = { budgetFor = null },
            validate = { if (money(it["amount"]) == null) "Type an amount." else null }) {
            m.queue("budget", m.fields("category", c, "amount", Ledger.plain(money(it["amount"])!!)), "Budget for $c"); budgetFor = null
        }
    }
}

/** One line when closed; categories with budgets and six months of bars when open. */
@Composable
private fun Insights(m: Model, month: String, open: Boolean, onToggle: () -> Unit, onMonth: (String) -> Unit,
                     onCategory: (String) -> Unit, onBudget: (String) -> Unit) {
    val L = m.L
    val mm = L.month(month)
    val cats = mm.spentBy.entries.sortedByDescending { it.value }
    val name = monthName(month)
    Card2(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), onClick = if (open) null else onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onToggle)) {
            Column(Modifier.weight(1f)) {
                Muted("Insights · $name", size = 13)
                Text(if (cats.isEmpty()) "Nothing spent yet" else "${m.fmt(mm.spent)} spent · ${cats.first().key} is highest", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Close insights" else "Open insights", tint = X.muted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 14.dp)) {
                MonthBars(m, month, onMonth)
                Spacer(Modifier.height(14.dp))
                val rows = (cats.map { it.key } + L.budgets.keys.filter { b -> cats.none { it.key.equals(b, true) } })
                for (c in rows) {
                    val spent = mm.spentBy[c] ?: BigDecimal.ZERO
                    val budget = L.budgets[c]
                    val near = budget != null && spent.toDouble() >= budget.toDouble() * 0.8
                    val over = budget != null && spent > budget
                    Row(Modifier.fillMaxWidth().clickable { onCategory(c) }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(categoryIcon(c), 36.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Row {
                                Text(c, Modifier.weight(1f), fontSize = 15.sp)
                                Text(m.cmp(spent) + (budget?.let { " of " + m.cmp(it) } ?: ""), fontSize = 14.sp,
                                    color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            }
                            Meter(spent.toDouble(), (budget ?: mm.spent).toDouble(), if (near) X.warn else X.orange, Modifier.padding(top = 5.dp))
                            if (c.equals("Commute", true) && spent.signum() > 0) {
                                val ym = YearMonth.parse(month)
                                val end = if (ym == YearMonth.now()) LocalDate.now() else ym.atEndOfMonth()
                                val work = (1..end.dayOfMonth).count { ym.atDay(it).dayOfWeek.value <= 5 }.coerceAtLeast(1)
                                val before = L.month(ym.minusMonths(1).toString()).spentBy.entries.firstOrNull { it.key.equals(c, true) }?.value
                                Muted("About " + m.fmt(spent.divide(BigDecimal(work), 0, java.math.RoundingMode.HALF_UP)) + " a working day ($work so far)" +
                                        (before?.let { " · " + monthName(ym.minusMonths(1).toString()) + " was " + m.cmp(it) } ?: ""), size = 12)
                            }
                            if (over) Text("Over by " + m.fmt(spent - budget!!), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                            else if (near) Text("Nearly used: " + m.fmt(budget!! - spent) + " left", fontSize = 12.sp, color = X.warn)
                        }
                        IconButton(onClick = { onBudget(c) }) { Icon(Icons.Rounded.Tune, "Set a budget for $c", Modifier.size(20.dp), tint = X.muted) }
                    }
                }
                if (rows.isEmpty()) Muted("Add what you spend and it's grouped here.")
            }
        }
    }
}

/** Six months of spending; tap a bar to see that month. */
@Composable
internal fun MonthBars(m: Model, picked: String, onPick: (String) -> Unit) {
    val L = m.L
    val now = YearMonth.now()
    val months = (5 downTo 0).map { now.minusMonths(it.toLong()).toString() }
    val spent = months.map { L.month(it).spent }
    val top = spent.maxOf { it.toDouble() }.coerceAtLeast(1.0)
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        months.forEachIndexed { i, ym ->
            val on = ym == picked
            Column(Modifier.weight(1f).fillMaxHeight().clickable { onPick(ym) }.semantics { contentDescription = monthName(ym) + ", spent " + L.fmt(spent[i]) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(if (on) m.cmp(spent[i]) else "", fontSize = 11.sp, maxLines = 1, softWrap = false)
                Box(Modifier.fillMaxWidth(0.62f).fillMaxHeight(((spent[i].toDouble() / top) * 0.68).toFloat().coerceAtLeast(0.012f))
                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (on) X.orange else X.orange.copy(alpha = 0.35f)))
                Text(monthName(ym).take(3), Modifier.padding(top = 4.dp), fontSize = 12.sp, color = if (on) MaterialTheme.colorScheme.onSurface else X.muted,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}
