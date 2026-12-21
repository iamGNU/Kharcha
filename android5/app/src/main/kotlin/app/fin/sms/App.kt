package app.fin.sms

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.delay

class MainActivity : FragmentActivity() {
    private lateinit var m: Model
    private var unlocked by mutableStateOf(false)
    private var leftAt = 0L

    override fun onCreate(saved: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(saved)
        m = Model(this)
        handle(intent)
        try {       // long-press the app icon: Add entry
            getSystemService(android.content.pm.ShortcutManager::class.java)?.dynamicShortcuts = listOf(
                android.content.pm.ShortcutInfo.Builder(this, "add").setShortLabel("Add entry").setIcon(android.graphics.drawable.Icon.createWithResource(this, R.drawable.widget_add))
                    .setIntent(android.content.Intent(this, MainActivity::class.java).setAction(ACTION_ADD)).build())
        } catch (e: RuntimeException) {
            // the launcher may not support shortcuts
        }
        setContent {
            KharchaTheme {
                LaunchedEffect(m.hide, m.locked) {       // nothing readable in the recent-apps view
                    if (m.hide || m.locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                LaunchedEffect(Unit) { while (true) { delay(2000); m.poll() } }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (m.locked && !unlocked) LockScreen { unlock() }
                    else AnimatedContent(m.screen, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
                        label = "screen") { s ->
                        when (s) {
                            "welcome" -> Welcome(m)
                            "connect" -> Connect(m)
                            else -> if (Store.phoneOnly(this@MainActivity) && m.L.loaded && m.L.accounts.isEmpty()) FirstRun(m) else Main(m)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); handle(intent) }

    /** The widget's + and the app-icon shortcut open straight into a new entry. */
    private fun handle(i: android.content.Intent?) {
        if (i?.action == ACTION_ADD && m.screen == "main" && m.L.accounts.isNotEmpty()) { m.tab = 0; m.draft = Draft() }
    }

    override fun onStart() {
        super.onStart()
        m.celebrated = false        // a new visit: the next milestone waiting can show
        if (m.locked && (leftAt == 0L || System.currentTimeMillis() - leftAt > 120_000)) { unlocked = false; unlock() }
    }

    override fun onResume() {
        super.onResume()
        if (Store.phoneOnly(this) && !m.holding()) Local.commit(this)      // not while an Undo is on screen
        m.reload()
        if (Store.paired(this)) { SyncJob.schedulePeriodic(this); if (!m.holding()) m.syncNow(false) }
        quietOldReminders()
    }

    override fun onStop() { super.onStop(); leftAt = System.currentTimeMillis() }

    /** Kharcha never sends notifications. Versions before 5.6 could schedule a daily bill reminder: after the update,
     *  that job and its notification channel are removed, once. What's due shows on Today and Wealth instead. */
    private fun quietOldReminders() {
        val prefs = Store.prefs(this)
        if (prefs.getBoolean("reminders_gone", false)) return
        try {
            getSystemService(android.app.job.JobScheduler::class.java)?.cancel(3)        // Reminders.JOB_ID in 5.5
            getSystemService(android.app.NotificationManager::class.java)?.let { it.cancelAll(); it.deleteNotificationChannel("due") }
        } catch (e: RuntimeException) {
            // nothing was scheduled
        }
        prefs.edit().putBoolean("reminders_gone", true).remove("remind").apply()
    }

    /** Fingerprint, face or the phone's own PIN. A phone with no screen lock can't lock the app either. */
    fun unlock() {
        val kinds = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(kinds) != BiometricManager.BIOMETRIC_SUCCESS) { unlocked = true; return }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { unlocked = true }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Kharcha").setAllowedAuthenticators(kinds).build())
    }

    fun canLock(): Boolean = BiometricManager.from(this).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(Icons.Rounded.Lock, 72.dp)
        Text("Kharcha is locked", Modifier.padding(top = 20.dp), fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Button(onClick = onUnlock, Modifier.padding(top = 24.dp)) { Text("Unlock") }
    }
}

private class Tab(val name: String, val icon: ImageVector)

@Suppress("DEPRECATION")
private val TABS = listOf(Tab("Today", Icons.Rounded.Home), Tab("Entries", Icons.Rounded.ReceiptLong),
    Tab("Plan", Icons.Rounded.Flag), Tab("Wealth", Icons.Rounded.AccountBalanceWallet))

@Composable
internal fun Main(m: Model) {
    var profile by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    BackHandler(m.tab != 0) { m.tab = 0 }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).statusBarsPadding()) {
                AnimatedContent(m.tab, transitionSpec = {
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { if (targetState > initialState) it / 12 else -it / 12 }) togetherWith fadeOut(tween(120))
                }, label = "tab") { tab ->
                    when (tab) {
                        1 -> Entries(m)
                        2 -> PlanScreen(m)
                        3 -> WealthScreen(m)
                        else -> Today(m) { profile = true }
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().height(68.dp), verticalAlignment = Alignment.CenterVertically) {
                    TabItem(m, 0); TabItem(m, 1)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        FilledIconButton(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); m.draft = Draft() },
                            modifier = Modifier.size(54.dp)) { Icon(Icons.Rounded.Add, "Add an entry", Modifier.size(28.dp)) }
                    }
                    TabItem(m, 2); TabItem(m, 3)
                }
            }
        }
        // the note with Undo, just above the bar
        AnimatedVisibility(m.note != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp, start = 16.dp, end = 16.dp),
            enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
            val n = m.note
            Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.medium, shadowElevation = 6.dp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(n?.text ?: "", Modifier.weight(1f).padding(vertical = 14.dp), color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 14.sp)
                    if (n?.undo != null) TextButton(onClick = { m.undo(n) }) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) }
                }
            }
        }
    }
    m.draft?.let { AddSheet(m, it) { m.draft = null } }
    if (profile) Profile(m) { profile = false }
    // a milestone, celebrated the moment it happens on any tab, once nothing else is open: in the app, never a notification
    m.plan?.let { p -> if (m.draft == null && !m.holding() && !m.quiet && !profile) Celebrations(m, p) { m.tab = 2 } }
}

@Composable
private fun RowScope.TabItem(m: Model, i: Int) {
    val on = m.tab == i
    val c = if (on) MaterialTheme.colorScheme.primary else X.muted
    val inbox = if (i == 0) m.L.inbox.size else 0
    Column(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { m.tab = i },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BadgedBox(badge = { if (inbox > 0) Badge { Text("$inbox") } }) { Icon(TABS[i].icon, null, tint = c) }
        Text(TABS[i].name, fontSize = 12.sp, color = c, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
    }
}

/** The big title at the top of a tab, with room for buttons on the right. */
@Composable
internal fun Header(title: String, sub: String? = null, onSub: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Muted(sub, if (onSub != null) Modifier.clickable(onClickLabel = "Sync now", onClick = onSub) else Modifier, 13)
        }
        actions()
    }
}
