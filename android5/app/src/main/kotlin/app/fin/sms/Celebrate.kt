package app.fin.sms

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.launch

/** A real step forward with money, said once: what you did, why it matters, and what's next. */
internal class Moment(val key: String, val icon: ImageVector, val title: String, val body: String, val keep: String, val next: String?)

/** Everything worth celebrating right now, in the plan's order. Each shows once (see Celebrations). */
internal fun moments(m: Model, p: Plan): List<Moment> {
    val L = m.L
    val out = ArrayList<Moment>()
    fun next(after: String) = p.current.takeIf { it.isNotEmpty() && it != after }?.let { Plan.TITLE[it] }
    fun done(k: String) = p.step(k)?.status == "done"
    if (done("starter")) out.add(Moment("starter", stepIcon("starter"), "Your starter emergency fund is ready",
        "${m.fmt(p.step("starter")!!.have)} is set aside for surprises: a month of costs. A hospital visit or a broken phone won't turn into debt now.",
        "Keep saving first each month. Every step after this one gets easier.", next("starter")))
    if (done("health")) out.add(Moment("health", Icons.Rounded.MedicalServices, "You're covered",
        "Your health insurance is in place. One hospital stay can cost years of savings. Now your savings stay yours.",
        "Keep the premium in your plan, and keep setting money aside first.", next("health")))
    if (done("term")) out.add(Moment("term", Icons.Rounded.Shield, "Your family is protected",
        "Your term cover is in place. If the worst happens, the people who depend on you are looked after.",
        "Now what you save can go to building your future.", next("term")))
    if (done("debt") && p.cards.isNotEmpty()) out.add(Moment("debt", Icons.Rounded.CreditCard, "Card debt cleared",
        "No more card interest at 30–48% a year eating your money. Paying the full bill each month keeps it this way.",
        "What used to go on interest can now go to savings.", next("debt")))
    if (done("full")) out.add(Moment("full", stepIcon("full"), "Your full emergency fund is ready",
        "${p.months} months of costs, ${m.fmt(p.step("full")!!.have)}, set aside. Losing a job or a big repair is now an inconvenience, not a crisis.",
        "Next, your savings start working for you.", next("full")))
    if (done("invest")) out.add(Moment("invest", Icons.Rounded.TrendingUp, "On track for your goals",
        "Your goals are getting what they need each month.",
        "Keep the SIPs going through ups and downs. Time does the heavy lifting.", null))
    for (g in p.goals) if (g.status == "done") out.add(Moment("goal:${g.goal.name}", Icons.Rounded.EmojiEvents, "Goal reached: ${g.goal.name}",
        "You saved ${m.cmp(g.have)} for ${g.goal.name} by setting money aside first.",
        "Enjoy it, then pick your next goal. The habit is the real win.", null))
    if (!p.expected && p.target.signum() > 0 && p.left.signum() == 0) out.add(Moment("month:${p.month}", Icons.Rounded.Savings, "You paid yourself first",
        "${m.fmt(p.setAside)} set aside before spending in ${monthName(p.month)}.",
        "Do it again next month and it becomes a habit you don't have to think about.", next("")))
    return out
}

/** Animations are off in the phone's settings: show the medal still, with no confetti. */
internal fun motionOff(c: Context): Boolean =
    android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Shows the next milestone not yet celebrated. What was already true when milestones began isn't news, so it's noted
 * quietly; after that, each one shows once, the moment it happens: never as a notification, only here in the app.
 */
@Composable
internal fun Celebrations(m: Model, p: Plan, onPlan: () -> Unit) {
    val prefs = Store.prefs(m.ctx)
    val all = moments(m, p)
    val seen = prefs.getStringSet("milestones", emptySet())!!
    if (!prefs.getBoolean("milestones_init", false)) {
        prefs.edit().putStringSet("milestones", seen + all.map { it.key }).putBoolean("milestones_init", true).apply()
        return
    }
    // one at a time: two reached together (a goal and this month's saving) don't stack up; the next waits for the next visit
    if (m.celebrated) return
    val next = all.firstOrNull { !seen.contains(it.key) } ?: return
    fun done() { prefs.edit().putStringSet("milestones", prefs.getStringSet("milestones", emptySet())!! + next.key).apply(); m.celebrated = true }
    Celebration(next, m.buzz, onDone = { done() }, onPlan = { done(); onPlan() })
}

private val CONFETTI = listOf(Color(0xFF1F6FEB), Color(0xFF5FE6B4), Color(0xFFFFB020), Color(0xFFFF6B6B), Color(0xFF4A9BFF), Color(0xFFB98CFF))

private class Bit(val angle: Float, val speed: Float, val spin: Float, val turn0: Float, val sway: Float, val phase: Float,
                  val color: Color, val w: Float, val h: Float, val round: Boolean, val delay: Float)

/** The moment itself: confetti bursting from a medal that draws itself in, then what it means and what's next. */
@Composable
internal fun Celebration(mo: Moment, buzz: Boolean, onDone: () -> Unit, onPlan: () -> Unit) {
    val ctx = LocalContext.current
    val still = remember { motionOff(ctx) }
    val haptic = LocalHapticFeedback.current
    val ring = remember { Animatable(if (still) 1f else 0f) }
    val pop = remember { Animatable(if (still) 1f else 0f) }
    val words = remember { Animatable(if (still) 1f else 0f) }
    val burst = remember { Animatable(0f) }
    val bits = remember {
        val r = Random(mo.key.hashCode())
        List(110) {
            Bit(angle = (-PI / 2 + (r.nextFloat() - 0.5f) * PI * 1.25).toFloat(), speed = 0.55f + r.nextFloat() * 0.85f,
                spin = (r.nextFloat() - 0.5f) * 900f, turn0 = r.nextFloat() * 360f, sway = 6f + r.nextFloat() * 14f, phase = r.nextFloat() * 6.28f,
                color = CONFETTI[r.nextInt(CONFETTI.size)], w = 6f + r.nextFloat() * 6f, h = 9f + r.nextFloat() * 9f, round = r.nextFloat() < 0.3f,
                delay = if (it < 70) 0f else 0.12f + r.nextFloat() * 0.2f)
        }
    }
    LaunchedEffect(mo.key) {
        if (buzz) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (still) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            launch { ring.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            launch { kotlinx.coroutines.delay(250); pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 260f)) }
            launch { kotlinx.coroutines.delay(350); burst.animateTo(1f, tween(3400, easing = LinearEasing)) }
            launch { kotlinx.coroutines.delay(500); words.animateTo(1f, tween(450)) }
        }
    }
    val glow by rememberInfiniteTransition(label = "glow").animateFloat(0.55f, 1f,
        infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Surface(Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Medal(mo.icon, ring.value, pop.value, if (still) 0.8f else glow)
                    Column(Modifier.alpha(words.value).offset(y = ((1 - words.value) * 16).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(mo.title, Modifier.padding(top = 20.dp), fontSize = 24.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = 30.sp)
                        Text(mo.body, Modifier.padding(top = 10.dp), fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
                        Surface(Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Savings, null, tint = MaterialTheme.colorScheme.primary)
                                Text(mo.keep, Modifier.padding(start = 12.dp), fontSize = 15.sp, lineHeight = 21.sp)
                            }
                        }
                        if (mo.next != null) Muted("Next on your path: ${mo.next}", Modifier.padding(top = 12.dp), 14)
                        Button(onClick = onDone, Modifier.padding(top = 20.dp).fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) {
                            Text("Keep going", fontSize = 16.sp)
                        }
                        if (mo.next != null) TextButton(onClick = onPlan) { Text("See my plan") }
                    }
                }
            }
            // confetti over everything, from the medal outwards, falling slowly away
            if (!still) Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                val t = burst.value * 3.4f
                if (t <= 0f) return@Canvas
                val cx = size.width / 2
                val cy = size.height * 0.33f
                val k = 2.1f                          // air: the burst slows down
                val g = size.height * 1.25f           // and falls
                for (b in bits) {
                    val s = t - b.delay
                    if (s <= 0f) continue
                    val v = b.speed * size.height * 1.15f
                    val e = (1 - exp(-k * s)) / k
                    val x = cx + cos(b.angle) * v * e + sin(b.phase + s * 5f) * b.sway * density
                    val y = cy + sin(b.angle) * v * e + g * (s / k - e / k)
                    if (y > size.height + 40f) continue
                    val fade = if (s > 2.6f) (1 - (s - 2.6f) / 0.8f).coerceIn(0f, 1f) else 1f
                    translate(x, y) {
                        rotate(b.turn0 + b.spin * s, Offset.Zero) {
                            val w = b.w * density * 0.8f
                            val h = (if (b.round) b.w else b.h) * density * 0.8f * (0.35f + 0.65f * kotlin.math.abs(cos(b.phase + s * 7f)))
                            if (b.round) drawCircle(b.color.copy(alpha = fade), w / 2, Offset.Zero)
                            else drawRect(b.color.copy(alpha = fade), Offset(-w / 2, -h / 2), Size(w, h))
                        }
                    }
                }
            }
        }
    }
}

/** A ring that draws itself round, a disc that pops in with the milestone's icon, and a soft glow with sparkles. */
@Composable
private fun Medal(icon: ImageVector, ring: Float, pop: Float, glow: Float) {
    val blue = Color(0xFF1F6FEB)
    val mint = Color(0xFF5FE6B4)
    Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(mint.copy(alpha = 0.35f * glow), Color.Transparent), c, r), r, c)
            val w = r * 0.13f
            val box = Size(r * 1.5f, r * 1.5f)
            val at = Offset(c.x - box.width / 2, c.y - box.height / 2)
            drawArc(blue.copy(alpha = 0.14f), 0f, 360f, false, at, box, style = Stroke(w))
            drawArc(Brush.sweepGradient(listOf(blue, mint, blue), c), -90f, 360f * ring, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            // four-point sparkles that twinkle around the ring once it's drawn
            for (i in 0 until 6) {
                val a = (i * 60 + 20) * PI / 180
                val d = r * (0.9f + 0.06f * (i % 2))
                val sz = r * (0.07f + 0.03f * (i % 3)) * ring * (0.6f + 0.4f * if (i % 2 == 0) glow else 1.6f - glow)
                val p = Offset(c.x + (cos(a) * d).toFloat(), c.y + (sin(a) * d).toFloat())
                val star = Path().apply {
                    moveTo(p.x, p.y - sz); quadraticTo(p.x, p.y, p.x + sz, p.y); quadraticTo(p.x, p.y, p.x, p.y + sz)
                    quadraticTo(p.x, p.y, p.x - sz, p.y); quadraticTo(p.x, p.y, p.x, p.y - sz); close()
                }
                drawPath(star, (if (i % 2 == 0) Color(0xFFFFB020) else mint).copy(alpha = ring))
            }
        }
        Box(Modifier.size(76.dp).scale(pop).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF4A9BFF), blue, Color(0xFF0E3FA8)))),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(40.dp), tint = Color.White)
        }
    }
}
