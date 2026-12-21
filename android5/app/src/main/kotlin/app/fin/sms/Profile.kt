@file:OptIn(ExperimentalMaterial3Api::class)
@file:Suppress("DEPRECATION")
package app.fin.sms

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

internal const val VERSION = "5.6"

/** What changed in each version, newest first. After an update, Today shows only the versions since the one you last saw. */
internal val RELEASES = listOf(
    "5.6" to listOf(
        "Check your bank balance: type what your bank app shows and Kharcha tells you if it matches, what a difference could be, and the entries since your last check. Once a week, Today asks.",
        "Lent someone money? Pick Lent when you add it and say who. Kharcha tracks what they owe and closes it when they pay you back (Paid back).",
        "Spent and Received only offer bank, cash, wallet and card. Savings, pots and FDs wait behind More, so a snack can't land in your emergency fund.",
        "Goals can set money aside inside your bank account. It stays in your bank, isn't counted as money to spend, and your bank balance still matches.",
        "Trips: save the rides you take together, like home to office, and add them all with one tap.",
        "Reaching a milestone, like your emergency fund or health cover, now gets a proper celebration.",
        "Kharcha no longer sends any notifications. What's due shows on Today and Wealth.",
    ),
    "5.5" to listOf(
        "While you type a note, tap anywhere in the amount area to get the number pad back.",
        "After an update, this note shows only what's new since your last version, and closes with Got it.",
    ),
    "5.4" to listOf(
        "After typing a note, tap the amount to get the number pad back. Done and closing the keyboard bring it back too, also in Moved.",
        "Changing an entry: the amount shows selected, so the first number you type replaces it.",
    ),
    "5.3" to listOf(
        "A new app icon: the \"left to spend\" ring around a rupee sign, now with a green end.",
    ),
    "5.2" to listOf(
        "Undo works after swiping an entry away, and now also after changing an entry or saving a split one. The Undo note stays a little longer.",
        "Done closes the keyboard and brings back the number pad. When the entry is complete, Save sits right next to it.",
    ),
    "5.1" to listOf(
        "Commute has its own tile when you add an entry, and its own line in Insights with the cost per working day.",
    ),
    "5.0" to listOf(
        "Today shows one number: what's left to spend today.",
        "One \"Do next\" card with the most useful thing to do now.",
        "A new way to add: type the amount, tap a category, done. Or type it in words, like \"120 chai\".",
        "Undo instead of \"Are you sure?\", and deleted entries are kept for 30 days.",
        "Check balance fixes an account that has drifted, in one step.",
        "\"I lent money\" and \"I borrowed\" without setting up accounts.",
        "Can I afford this? and a month in review, on the Plan tab.",
        "App lock, hide amounts, and encrypted automatic backups.",
    ),
)

/** True when version [a] comes after [b]: "5.10" is after "5.9". */
internal fun newer(a: String, b: String): Boolean {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
    return false
}

/** The changes since version [seen]. With none seen yet (or an unknown one), just this version's. */
internal fun changesSince(seen: String): List<Pair<String, List<String>>> =
    if (seen.isEmpty() || RELEASES.none { it.first == seen }) RELEASES.take(1) else RELEASES.filter { newer(it.first, seen) }

/** The list of changes, with a heading for each version when there's more than one. */
@Composable
internal fun Changes(list: List<Pair<String, List<String>>>) {
    for ((v, items) in list) {
        if (list.size > 1) Text("Version $v", Modifier.padding(top = 6.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = X.muted)
        for (t in items) Row { Icon(Icons.Rounded.Check, null, Modifier.padding(end = 10.dp).size(20.dp), tint = X.good); Text(t, fontSize = 15.sp, lineHeight = 22.sp) }
    }
}

@Composable
internal fun Profile(m: Model, onClose: () -> Unit) {
    val ctx = m.ctx
    val act = LocalContext.current as MainActivity
    val prefs = Store.prefs(ctx)
    val phone = Store.phoneOnly(ctx)
    val h = remember { Handler(Looper.getMainLooper()) }
    var page by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var backupOn by remember { mutableStateOf(Vault.on(ctx)) }
    var tree by remember { mutableStateOf<Uri?>(null) }
    var restoring by remember { mutableStateOf<Uri?>(null) }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION); tree = uri }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) restoring = uri }

    Sheet("Settings", onClose) {
        if (Sample.on(m)) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("You're looking at sample data.", fontWeight = FontWeight.Medium)
                Button(onClick = { Sample.leave(m); onClose() }, Modifier.padding(top = 8.dp)) { Text("Start for real") }
            }
        }
        Muted(if (phone) "Everything is kept on this phone." else "Synced with your laptop at ${Store.server(ctx)}. ${m.status()}.")
        Label("Privacy")
        Toggle(Icons.Rounded.Lock, "App lock", if (act.canLock()) "Fingerprint, face or your phone's PIN to open Kharcha" else "Set a screen lock on this phone first", m.locked, act.canLock()) {
            m.locked = it; prefs.edit().putBoolean("lock", it).apply()
        }
        Toggle(Icons.Rounded.VisibilityOff, "Hide amounts", "Shows •••• instead of figures, and hides the app in recent apps", m.hide) { m.hide = it; prefs.edit().putBoolean("hide", it).apply() }
        Item(Icons.Rounded.Shield, "Your data", "What's stored and where") { page = "data" }
        Label("Feel")
        Toggle(Icons.Rounded.Vibration, "Buzz on taps", "A short buzz when you save", m.buzz) { m.buzz = it; prefs.edit().putBoolean("buzz", it).apply() }
        Label("Your entries")
        Item(Icons.Rounded.RestoreFromTrash, "Recently deleted", "${m.trash().length()} kept for 30 days") { page = "trash" }
        if (phone && !Sample.on(m)) {
            Item(Icons.Rounded.Backup, "Automatic backup", if (backupOn) "Encrypted, weekly" + (Vault.last(ctx).takeIf { it > 0 }?.let { " · last " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } ?: "")
                else "Encrypted, weekly, to a folder you pick") { if (backupOn) page = "backup" else pickTree.launch(null) }
            Item(Icons.Rounded.SettingsBackupRestore, "Restore from a backup", "On a new phone, or to go back") { pickFile.launch(arrayOf("*/*")) }
        } else if (!phone) Muted("Backups: your laptop's folder is the master copy, and fin.py keeps its own backups.", size = 13)
        Label("Help")
        Item(Icons.Rounded.MenuBook, "Money words", "SIP, term plan, sweep-in FD… in two lines each") { page = "words" }
        Item(Icons.Rounded.NewReleases, "What's new", "Version $VERSION") { page = "new" }
        Label(if (phone) "Start over" else "Laptop")
        if (!phone) Item(Icons.Rounded.Wifi, "Find my laptop again", "If its address changed. Changes waiting here are kept.") {
            m.say("Looking for your laptop…")
            Thread { val found = Api.findMoved(ctx); val err = if (found == null) "Couldn't find it on this Wi-Fi." else Api.moveTo(ctx, found); h.post { m.say(err ?: "Found it at $found"); m.syncNow(false) } }.start()
        }
        if (!Sample.on(m)) Item(Icons.Rounded.DeleteForever, if (phone) "Erase everything on this phone" else "Disconnect from the laptop",
            if (phone) "Deletes all your entries here" else "Deletes this phone's copy and any changes not yet synced") { confirm = if (phone) "erase" else "disconnect" }
    }

    when (page) {
        "data" -> Sheet("Your data", { page = "" }) {
            for (t in listOf("Kharcha stores your accounts, entries, budgets, goals, policies and plan answers in its own private storage on this phone.",
                if (phone) "Nothing leaves the phone. There is no account, no server, no ads and no analytics." else "It talks only to your own laptop, on your home Wi-Fi, and nowhere else. No account, no ads, no analytics.",
                "It can't read your SMS. A bank message reaches Kharcha only when you share it from your messages app.",
                "App lock uses your phone's fingerprint, face or PIN. Kharcha never sees them.",
                "A backup is encrypted with your passphrase before it's written to the folder you chose. Without the passphrase nobody can read it, including you, so keep it somewhere safe.",
                "If the app crashes, nothing is sent anywhere."))
                Row { Text("•", Modifier.width(18.dp), color = X.muted); Text(t, fontSize = 15.sp, lineHeight = 22.sp) }
        }
        "new" -> Sheet("What's new", { page = "" }) {
            Changes(RELEASES)
            Button(onClick = { page = "" }, Modifier.fillMaxWidth().padding(top = 8.dp).height(50.dp), shape = MaterialTheme.shapes.medium) { Text("Close") }
        }
        "words" -> Sheet("Money words", { page = "" }) {
            for ((w, meaning) in MEANINGS) Column { Text(w, fontWeight = FontWeight.Medium, fontSize = 16.sp); Text(meaning, fontSize = 15.sp, lineHeight = 22.sp, color = X.muted) }
        }
        "trash" -> Sheet("Recently deleted", { page = "" }) {
            val all = m.trash()
            m.tick
            if (all.length() == 0) Muted("Nothing here. Deleted entries wait 30 days before they're gone for good.")
            for (i in all.length() - 1 downTo 0) all.optJSONObject(i)?.let { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.optString("description").ifEmpty { f.optString("category").ifEmpty { "Transfer" } } + " · " + m.fmt(Ledger.parse(f.optString("amount")) ?: java.math.BigDecimal.ZERO), fontSize = 15.sp)
                        Muted(dayLabel(f.optString("date")) + " · deleted " + dayLabel(f.optString("deleted")).lowercase(), size = 13)
                    }
                    TextButton(onClick = { m.restore(i) }) { Text("Restore") }
                }
            }
        }
        "backup" -> Sheet("Automatic backup", { page = "" }) {
            Text("An encrypted copy is saved every week when you open Kharcha.", fontSize = 15.sp)
            Vault.last(ctx).takeIf { it > 0 }?.let { Muted("Last backup: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))) }
            Button(onClick = { Thread { val e = Vault.backup(ctx); h.post { m.say(e ?: "Backed up"); m.tick++ } }.start() }) { Text("Back up now") }
            OutlinedButton(onClick = { Vault.turnOff(ctx); backupOn = false; page = ""; m.say("Automatic backup is off. Files already saved stay where they are.") }) { Text("Turn off") }
        }
    }
    tree?.let { uri ->
        Passphrase("Choose a passphrase", "It locks your backups. Kharcha can't recover it, so write it down somewhere safe.", twice = true, onClose = { tree = null }) { pass ->
            tree = null
            Thread { Vault.setUp(ctx, uri, pass); val e = Vault.backup(ctx); h.post { backupOn = Vault.on(ctx); m.say(e ?: "Backup is on. First copy saved.") } }.start()
        }
    }
    restoring?.let { uri ->
        Passphrase("Backup passphrase", "This replaces everything now on this phone with the backup.", twice = false, onClose = { restoring = null }) { pass ->
            restoring = null
            Thread {
                val st = Vault.read(ctx, uri, pass)
                h.post { if (st == null) m.say("That passphrase doesn't open this file.") else { Store.restore(ctx, st); m.reload(); m.say("Restored: " + Backup.summary(st)); onClose() } }
            }.start()
        }
    }
    if (confirm.isNotEmpty()) AlertDialog(onDismissRequest = { confirm = "" },
        title = { Text(if (confirm == "erase") "Erase everything?" else "Disconnect?") },
        text = { Text(if (confirm == "erase") "All your entries, accounts and plan on this phone are deleted. This can't be undone." + (if (Vault.on(ctx)) " Your backup file stays." else " You have no backup.")
            else "This phone's copy is deleted" + (Store.ops(ctx).length().takeIf { it > 0 }?.let { ", including $it ${if (it == 1) "change" else "changes"} that haven't reached your laptop" } ?: "") + ". Your laptop's files aren't touched.") },
        confirmButton = { TextButton(onClick = {
            if (confirm == "disconnect") Store.forget(ctx)
            Store.wipeFinances(ctx); Store.setMode(ctx, ""); Vault.turnOff(ctx); prefs.edit().remove("trash").remove("milestones").remove("milestones_init").apply()
            confirm = ""; m.tab = 0; m.reload(); onClose()
        }) { Text(if (confirm == "erase") "Erase" else "Disconnect", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Cancel") } })
}

@Composable
private fun Label(text: String) = Text(text, Modifier.padding(top = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Item(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(icon, 38.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(title, fontSize = 16.sp); Muted(sub, size = 13) }
    }

@Composable
private fun Toggle(icon: ImageVector, title: String, sub: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(icon, 38.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(title, fontSize = 16.sp); Muted(sub, size = 13) }
        Switch(on, onChange, enabled = enabled)
    }

@Composable
private fun Passphrase(title: String, body: String, twice: Boolean, onClose: () -> Unit, onOk: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(body)
            OutlinedTextField(a, { a = it; error = "" }, label = { Text("Passphrase") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (twice) OutlinedTextField(b, { b = it; error = "" }, label = { Text("Type it again") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        }
    }, confirmButton = { TextButton(onClick = {
        error = when { twice && a.length < 8 -> "Use at least 8 characters."; twice && a != b -> "The two don't match."; a.isEmpty() -> "Type the passphrase."; else -> "" }
        if (error.isEmpty()) onOk(a.toCharArray())
    }) { Text("OK") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}
