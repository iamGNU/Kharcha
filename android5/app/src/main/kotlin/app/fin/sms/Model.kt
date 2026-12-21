package app.fin.sms

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate

/** How long a note with Undo stays. */
internal const val UNDO_MS = 8000L

/** A short note at the bottom, with an optional Undo. */
internal class Note(val text: String, val undo: (() -> Unit)? = null, val id: Long = System.nanoTime())

/** What the entry sheet opens with. */
internal class Draft(val edit: Ledger.Tx? = null, val type: String = "expense", val from: String = "", val to: String = "",
            val amount: BigDecimal? = null, val note: String = "", val item: Ledger.Item? = null)

/** Everything the screens share: the loaded finances, saving changes, undo, and sync with the laptop. */
internal class Model(val ctx: Context) {
    private val h = Handler(Looper.getMainLooper())
    var L: Ledger by mutableStateOf(Ledger.load(ctx))
        private set
    var plan: Plan? by mutableStateOf(null)
        private set
    var screen by mutableStateOf(wanted())
    var tab by mutableStateOf(0)
    var busy by mutableStateOf(false)
    var tick by mutableStateOf(0)                      // bumps when sync status may have changed
    var note: Note? by mutableStateOf(null)
    var draft: Draft? by mutableStateOf(null)
    var hide by mutableStateOf(Store.prefs(ctx).getBoolean("hide", false))
    var locked by mutableStateOf(Store.prefs(ctx).getBoolean("lock", false))
    var quiet by mutableStateOf(false)                  // the update note is showing: celebrations wait for it
    var celebrated by mutableStateOf(false)             // one celebration per visit; a second one waits for the next
    private var seen = -1L

    init { reload() }

    fun wanted(): String = when {
        Store.phoneOnly(ctx) || Store.paired(ctx) -> "main"
        Store.mode(ctx) == "laptop" -> "connect"
        else -> "welcome"
    }

    fun reload() {
        seen = Store.version.toLong()
        L = Ledger.load(ctx)
        plan = if (L.loaded) Plan.of(L) else null
        screen = wanted()
        tick++
        TodayWidget.refresh(ctx)
    }

    /** Called every couple of seconds while the app is open: picks up background sync. */
    fun poll() { if (Store.version.toLong() != seen || screen != wanted()) reload() else tick++ }

    fun fields(vararg kv: Any?): JSONObject {
        val o = JSONObject()
        var i = 0
        while (i + 1 < kv.size) { o.put(kv[i] as String, kv[i + 1] ?: ""); i += 2 }
        return o
    }

    /** Saves a change on the phone, shows it at once, and sends it when the laptop is reachable. */
    fun queue(kind: String, f: JSONObject, label: String, sync: Boolean = true): String {
        val id = Store.addOp(ctx, kind, f, label)
        changed(sync)
        return id
    }

    /** Saves a named thing (goal, policy, regular payment): changes it in place if it's still only on the phone. */
    fun put(kind: String, f: JSONObject, label: String, id: String?, opId: String?) {
        if (opId != null) { Store.updateOp(ctx, opId, f, label); changed() }
        else { if (!id.isNullOrEmpty()) f.put("id", id); queue(kind, f, label) }
    }

    fun drop(kind: String, label: String, id: String, opId: String?) {
        if (opId != null) { Store.removeOps(ctx, setOf(opId)); changed() } else queue(kind, fields("id", id), label)
    }

    fun changed(sync: Boolean = true) {
        if (holding()) { reload(); return }        // an Undo is on screen: saved for good (and sent) when it goes
        Local.commit(ctx)
        reload()
        if (sync) { SyncJob.scheduleNow(ctx); syncNow(false) }
    }

    /** True while a note with Undo is showing. Nothing is saved for good or sent to the laptop until it goes. */
    fun holding(): Boolean = note?.undo != null

    /** A change you can take back for a few seconds. It shows at once and is saved for good when the note goes. */
    fun undoable(kind: String, f: JSONObject, label: String, said: String, redo: (() -> Unit)? = null, after: (() -> Unit)? = null) =
        offer(said, setOf(Store.addOp(ctx, kind, f, label)), redo, after)

    /** Several entries saved together (a split payment): Undo takes them all back. */
    fun undoableAll(adds: List<Pair<JSONObject, String>>, said: String) =
        offer(said, adds.map { (f, label) -> Store.addOp(ctx, "add", f, label) }.toSet(), null, null)

    /** Several changes of any kind saved together (a new person's account and the money lent them): Undo takes them all back. */
    fun undoableOps(ops: List<Triple<String, JSONObject, String>>, said: String) =
        offer(said, ops.map { (kind, f, label) -> Store.addOp(ctx, kind, f, label) }.toCollection(LinkedHashSet()), null, null)

    /** Changing an entry. One that's already saved becomes delete + add; one still waiting on the phone is changed in place. */
    fun undoableEdit(t: Ledger.Tx, f: JSONObject, label: String, said: String) {
        val opId = t.opId
        if (t.pending() && opId != null) {
            val before = pendingFields(opId)
            Store.updateOp(ctx, opId, f, label)
            reload()
            show(Note(said, undo = {
                if (before != null && pendingFields(opId) != null) { Store.updateOp(ctx, opId, before, t.title()); reload(); say("Undone") }
                else say("Too late to undo. Open the entry to change it.")
            }))
        } else offer(said, linkedSetOf(Store.addOp(ctx, "delete", fields("id", t.id), "Edit $label"), Store.addOp(ctx, "add", f, label)), null, null)
    }

    /** Shows the note with Undo; the changes are saved for good (and sent to the laptop) when it goes. */
    private fun offer(said: String, ids: Set<String>, redo: (() -> Unit)?, after: (() -> Unit)?) {
        reload()
        show(Note(said, undo = {
            val pending = pendingIds()
            if (pending.containsAll(ids)) { Store.removeOps(ctx, ids); reload(); after?.invoke(); say("Undone") }
            else if (redo != null) { redo(); after?.invoke(); say("Undone") }
            else say("Too late to undo. Open the entry to change it.")
        }))
    }

    private fun show(n: Note) {
        note = n
        // a newer note with Undo saves everything when it goes; otherwise this one does
        h.postDelayed({ if (note === n) note = null; if (!holding()) changed() }, UNDO_MS)
    }

    /** Taps Undo once: a second tap on the same note does nothing. */
    fun undo(n: Note) {
        if (note !== n) return
        note = null
        n.undo?.invoke()
    }

    private fun pendingIds(): Set<String> {
        val ops = Store.ops(ctx)
        return (0 until ops.length()).mapNotNull { ops.optJSONObject(it)?.optString("op_id") }.toSet()
    }

    private fun pendingFields(opId: String): JSONObject? {
        val ops = Store.ops(ctx)
        for (i in 0 until ops.length()) {
            val o = ops.optJSONObject(i) ?: continue
            if (o.optString("op_id") == opId) return o.optJSONObject("fields")?.let { JSONObject(it.toString()) }
        }
        return null
    }

    /** True when this saved entry already has a delete waiting (so it can't be deleted twice). */
    private fun deleting(id: String): Boolean {
        val ops = Store.ops(ctx)
        return (0 until ops.length()).any { i -> ops.optJSONObject(i)?.let { it.optString("kind") == "delete" && it.optJSONObject("fields")?.optString("id") == id } == true }
    }

    fun say(text: String) {
        val n = Note(text)
        note = n
        h.postDelayed({ if (note === n) note = null }, 3000)
    }

    var buzz by mutableStateOf(Store.prefs(ctx).getBoolean("buzz", true))

    /** Deleted entries wait here for 30 days. */
    fun trash(): org.json.JSONArray = try { org.json.JSONArray(Store.prefs(ctx).getString("trash", "[]")) } catch (e: org.json.JSONException) { org.json.JSONArray() }

    private fun toTrash(f: JSONObject) {
        val keep = org.json.JSONArray()
        val cut = LocalDate.now().minusDays(30).toString()
        val old = trash()
        for (i in 0 until old.length()) old.optJSONObject(i)?.let { if (it.optString("deleted") >= cut) keep.put(it) }
        keep.put(JSONObject(f.toString()).put("deleted", today()))
        Store.prefs(ctx).edit().putString("trash", keep.toString()).apply()
    }

    /** An undone delete: the entry is back, so it leaves Recently deleted. */
    private fun untrash(f: JSONObject) {
        val all = trash()
        for (i in all.length() - 1 downTo 0) {
            val o = all.optJSONObject(i) ?: continue
            val same = JSONObject(o.toString()).apply { remove("deleted") }.toString() == f.toString()
            if (same) {
                val keep = org.json.JSONArray()
                for (j in 0 until all.length()) if (j != i) keep.put(all.get(j))
                Store.prefs(ctx).edit().putString("trash", keep.toString()).apply()
                return
            }
        }
    }

    fun restore(i: Int) {
        val all = trash()
        val f = all.optJSONObject(i) ?: return
        val keep = org.json.JSONArray()
        for (j in 0 until all.length()) if (j != i) keep.put(all.get(j))
        Store.prefs(ctx).edit().putString("trash", keep.toString()).apply()
        f.remove("deleted")
        queue("add", f, f.optString("description").ifEmpty { f.optString("category") })
        say("Restored")
    }

    fun delete(t: Ledger.Tx) {
        val said = "Deleted " + L.fmt(t.amount) + " · " + t.title()
        val again = fields("type", t.type, "amount", Ledger.plain(t.amount), "account", t.account, "to", t.to,
            "category", if (t.type == "transfer") "" else t.category, "description", t.description, "date", t.date)
        if (!t.pending() && deleting(t.id)) return
        toTrash(again)
        if (t.pending()) {
            Store.removeOps(ctx, setOf(t.opId))
            reload()
            show(Note(said, undo = { queue("add", again, t.title()); untrash(again); say("Undone") }))
        } else {
            undoable("delete", fields("id", t.id), "Delete " + t.title(), said, redo = { queue("add", again, t.title()) }, after = { untrash(again) })
        }
    }

    fun syncNow(look: Boolean) {
        if (busy || !Store.paired(ctx)) return
        busy = true
        Thread {
            Api.sync(ctx, true, look)
            h.post { busy = false; poll() }
        }.start()
    }

    fun status(): String {
        tick
        if (Store.phoneOnly(ctx)) return "Kept on this phone"
        val waiting = Store.ops(ctx).length() + Store.queue(ctx).length()
        val last = Store.lastOk(ctx)
        return when {
            busy -> "Syncing…"
            waiting > 0 -> "$waiting ${if (waiting == 1) "change waits" else "changes wait"} for home Wi-Fi"
            last == 0L -> "Not synced yet"
            !Store.lastReached(ctx) -> "Away from home · synced " + ago(last)
            else -> "Synced " + ago(last)
        }
    }

    private fun ago(t: Long): String = if (android.text.format.DateUtils.isToday(t))
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))
    else java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(t))

    // ---- money as text; "hide amounts" blurs every figure
    fun cmp(v: BigDecimal): String = if (hide) "••••" else L.cmp(v)
    fun cmp(v: Double): String = if (hide) "••••" else L.cmp(v)
    fun fmt(v: BigDecimal): String = if (hide) "••••" else L.fmt(v)

    fun today(): String = LocalDate.now().toString()

    fun spentOn(date: String): BigDecimal =
        L.txs.filter { it.type == "expense" && it.date == date }.fold(BigDecimal.ZERO) { a, t -> a + t.amount }
}
