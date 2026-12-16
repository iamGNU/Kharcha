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
        Local.commit(ctx)
        reload()
        if (sync) { SyncJob.scheduleNow(ctx); syncNow(false) }
    }

    /** A change you can take back for a few seconds. It shows at once and is saved for good when the note goes. */
    fun undoable(kind: String, f: JSONObject, label: String, said: String, redo: (() -> Unit)? = null) {
        val id = Store.addOp(ctx, kind, f, label)
        reload()
        val n = Note(said, undo = {
            val ops = Store.ops(ctx)
            val still = (0 until ops.length()).any { ops.optJSONObject(it)?.optString("op_id") == id }
            if (still) { Store.removeOps(ctx, setOf(id)); reload(); say("Undone") }
            else if (redo != null) { redo(); say("Undone") }
            else say("Too late to undo. Open the entry to delete it.")
        })
        note = n
        h.postDelayed({ if (note === n) note = null; changed() }, 5000)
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
        toTrash(again)
        if (t.pending()) {
            Store.removeOps(ctx, setOf(t.opId))
            reload()
            val n = Note(said, undo = { queue("add", again, t.title()); say("Undone") })
            note = n
            h.postDelayed({ if (note === n) note = null }, 5000)
        } else {
            undoable("delete", fields("id", t.id), "Delete " + t.title(), said) { queue("add", again, t.title()) }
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

/** For Reminders.java, which words dates the way 4.5's screens did. */
object WealthUi {
    @JvmStatic
    fun shortDate(iso: String): String = try {
        val d = LocalDate.parse(iso)
        d.dayOfMonth.toString() + " " + d.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
    } catch (e: RuntimeException) { iso }
}
