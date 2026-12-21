@file:Suppress("DEPRECATION")
package app.fin.sms

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

// ---------------------------------------------------------------- icons (drawn, the same on every phone)

private val CATEGORY_ICONS: List<Pair<ImageVector, List<String>>> = listOf(
    Icons.Rounded.ShoppingCart to listOf("grocer", "kirana", "vegetable", "fruit", "supermarket", "blinkit", "zepto", "bigbasket", "milk"),
    Icons.Rounded.LocalCafe to listOf("coffee", "chai", "cafe", "tea"),
    Icons.Rounded.Restaurant to listOf("food", "eat", "restaurant", "dining", "swiggy", "zomato", "lunch", "dinner", "breakfast", "snack", "meal", "tiffin", "canteen"),
    Icons.Rounded.Home to listOf("rent", "house", "home", "maintenance", "society", "furniture"),
    Icons.Rounded.Commute to listOf("commute", "office"),
    Icons.Rounded.LocalGasStation to listOf("fuel", "petrol", "diesel", "cng"),
    Icons.Rounded.Flight to listOf("flight", "air", "trip", "holiday", "vacation", "hotel", "tour"),
    Icons.Rounded.DirectionsBus to listOf("travel", "transport", "cab", "taxi", "uber", "ola", "auto", "metro", "bus", "train", "commute", "rapido", "parking", "toll"),
    Icons.Rounded.DirectionsCar to listOf("car", "vehicle", "bike", "scooter", "servicing"),
    Icons.Rounded.ShoppingBag to listOf("shopping", "clothes", "clothing", "amazon", "flipkart", "myntra", "shoes", "fashion"),
    Icons.Rounded.Wifi to listOf("internet", "wifi", "broadband", "fiber", "fibre"),
    Icons.Rounded.PhoneAndroid to listOf("phone", "mobile", "recharge"),
    Icons.Rounded.Autorenew to listOf("subscription", "spotify", "netflix", "prime", "youtube", "hotstar", "ott"),
    Icons.Rounded.Lightbulb to listOf("electricity", "power", "bill", "utilit", "water", "gas", "cylinder"),
    Icons.Rounded.Movie to listOf("fun", "entertainment", "movie", "cinema", "party", "outing", "game", "concert"),
    Icons.Rounded.LocalHospital to listOf("health", "medical", "medicine", "doctor", "pharmacy", "hospital", "clinic", "dental"),
    Icons.Rounded.FitnessCenter to listOf("gym", "fitness", "sport", "yoga"),
    Icons.Rounded.School to listOf("education", "book", "course", "fees", "school", "college", "tuition", "learning"),
    Icons.Rounded.CardGiftcard to listOf("gift", "wedding", "festival", "diwali"),
    Icons.Rounded.Work to listOf("salary", "wage", "bonus", "payroll", "stipend", "pay"),
    Icons.Rounded.AccountBalance to listOf("interest", "dividend", "bank"),
    Icons.Rounded.Payments to listOf("refund", "cashback", "reimbursement"),
    Icons.Rounded.Laptop to listOf("freelance", "business", "client", "consulting", "software", "laptop"),
    Icons.Rounded.FamilyRestroom to listOf("family", "parents", "mom", "dad", "mother", "father"),
    Icons.Rounded.ContentCut to listOf("salon", "haircut", "grooming", "beauty", "spa"),
    Icons.Rounded.Shield to listOf("insurance", "premium", "policy"),
    Icons.Rounded.Receipt to listOf("emi", "loan", "tax", "fine", "fee"),
    Icons.Rounded.TrendingUp to listOf("invest", "sip", "mutual", "stock", "share"),
    Icons.Rounded.Handshake to listOf("donation", "charity", "lent", "borrowed", "repaid", "repay", "back"),
    Icons.Rounded.Pets to listOf("pet", "dog", "vet"),
    Icons.Rounded.ChildCare to listOf("kid", "child", "baby", "toy"),
    Icons.Rounded.Tune to listOf("adjustment", "miscellaneous", "misc"),
)

internal fun categoryIcon(category: String?): ImageVector {
    val words = (category ?: "").lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+"))
    for ((icon, keys) in CATEGORY_ICONS) for (k in keys) for (w in words) {
        if (if (k.length <= 3) w == k else w.startsWith(k)) return icon
    }
    return Icons.Rounded.Category
}

internal fun accountIcon(type: String?): ImageVector = when ((type ?: "").lowercase(Locale.ROOT)) {
    "bank" -> Icons.Rounded.AccountBalance
    "cash" -> Icons.Rounded.Payments
    "card" -> Icons.Rounded.CreditCard
    "wallet" -> Icons.Rounded.AccountBalanceWallet
    "savings", "pot" -> Icons.Rounded.Savings
    "loan" -> Icons.Rounded.Receipt
    "receivable" -> Icons.Rounded.Handshake
    "fd", "rd" -> Icons.Rounded.Lock
    "stocks" -> Icons.Rounded.BarChart
    else -> Icons.Rounded.TrendingUp
}

internal fun stepIcon(key: String): ImageVector = when (key) {
    "starter" -> Icons.Rounded.Spa
    "health" -> Icons.Rounded.MedicalServices
    "term" -> Icons.Rounded.Shield
    "debt" -> Icons.Rounded.CreditCard
    "full" -> Icons.Rounded.Umbrella
    else -> Icons.Rounded.TrendingUp
}

internal fun txIcon(t: Ledger.Tx): ImageVector = if (t.type == "transfer") Icons.Rounded.SwapHoriz else categoryIcon(t.category)

@Composable
internal fun Avatar(icon: ImageVector, size: Dp = 40.dp, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
           bg: Color = MaterialTheme.colorScheme.surfaceVariant) {
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = tint)
    }
}

// ---------------------------------------------------------------- building blocks

@Composable
internal fun Card2(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, tint: Boolean = false,
          content: @Composable ColumnScope.() -> Unit) {
    val color = if (tint) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val m = modifier.fillMaxWidth()
    if (onClick != null) Surface(onClick = onClick, modifier = m, shape = MaterialTheme.shapes.large, color = color,
        border = if (tint) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(18.dp), content = content)
    } else Surface(modifier = m, shape = MaterialTheme.shapes.large, color = color,
        border = if (tint) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 14) =
    Text(text, modifier, color = X.muted, fontSize = size.sp, lineHeight = (size * 1.35).sp)

/** A number that counts to its new value instead of jumping. */
@Composable
internal fun rememberCount(target: BigDecimal): BigDecimal {
    val a by animateFloatAsState(target.toFloat(), tween(450), label = "count")
    return if (kotlin.math.abs(a - target.toFloat()) < 1f) target else BigDecimal(a.toLong())
}

internal class Slice(val label: String, val value: Double, val color: Color)

/** A ring of slices clockwise from the top, drawn in; what's missing from `whole` stays as the grey track. */
@Composable
internal fun Ring(slices: List<Slice>, whole: Double, size: Dp, thick: Dp, modifier: Modifier = Modifier,
         center: @Composable () -> Unit = {}) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(700)) }
    val track = X.line
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val w = thick.toPx()
            val box = Size(this.size.width - w, this.size.height - w)
            val at = Offset(w / 2, w / 2)
            drawArc(track, 0f, 360f, false, at, box, style = Stroke(w))
            val total = maxOf(whole, slices.sumOf { maxOf(it.value, 0.0) })
            if (total <= 0) return@Canvas
            var angle = -90f
            val gap = if (slices.count { it.value > 0 } > 1) 2.5f else 0f
            for (s in slices) {
                if (s.value <= 0) continue
                val sweep = (s.value / total * 360).toFloat() * grow.value
                drawArc(s.color, angle + gap / 2, maxOf(0.8f, sweep - gap), false, at, box, style = Stroke(w, cap = StrokeCap.Butt))
                angle += sweep
            }
        }
        center()
    }
}

/** A thin bar: how far along, turning to `over` colour past the end. */
@Composable
internal fun Meter(value: Double, of: Double, color: Color, modifier: Modifier = Modifier) {
    val frac by animateFloatAsState(if (of <= 0) 0f else (value / of).toFloat().coerceIn(0f, 1f), tween(500), label = "meter")
    val bad = MaterialTheme.colorScheme.error
    Box(modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(X.soft).clearAndSetSemantics { }) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(CircleShape).background(if (of > 0 && value > of) bad else color))
    }
}

/** One entry: icon, what it was, where, how much. */
@Composable
internal fun TxRow(m: Model, t: Ledger.Tx, onClick: () -> Unit) {
    val transfer = t.type == "transfer"
    val title = if (transfer && t.description.isEmpty()) "To ${t.to}" else t.title()
    val sub = (if (transfer) "From ${t.account}" else (if (t.description.isEmpty()) t.account else "${t.category} · ${t.account}")) +
            if (t.pending()) " · not synced" else ""
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(txIcon(t))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(sub, size = 13)
        }
        Text((if (t.type == "income") "+" else "") + m.fmt(t.amount), fontSize = 16.sp, fontWeight = FontWeight.Medium,
            color = when (t.type) { "income" -> X.good; "transfer" -> X.muted; else -> MaterialTheme.colorScheme.onSurface })
    }
}

internal fun monthName(ym: String): String = LocalDate.parse("$ym-01").month.getDisplayName(TextStyle.FULL, Locale.getDefault())

internal fun dayLabel(iso: String): String {
    val d = try { LocalDate.parse(iso) } catch (e: RuntimeException) { return iso }
    val now = LocalDate.now()
    return when (d) {
        now -> "Today"
        now.minusDays(1) -> "Yesterday"
        else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + ", " + d.dayOfMonth + " " +
                d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + if (d.year != now.year) " ${d.year}" else ""
    }
}
