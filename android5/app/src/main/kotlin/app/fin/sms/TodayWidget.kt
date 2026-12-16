package app.fin.sms

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

const val ACTION_ADD = "app.fin.sms.ADD"

/** Home-screen widget: what's left to spend today, and a + that opens a new entry. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        val v = try { views(c) } catch (e: RuntimeException) { return }
        for (id in ids) mgr.updateAppWidget(id, v)
    }

    companion object {
        fun refresh(c: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(c)
                val ids = mgr.getAppWidgetIds(ComponentName(c, TodayWidget::class.java))
                if (ids.isNotEmpty()) { val v = views(c); for (id in ids) mgr.updateAppWidget(id, v) }
            } catch (e: RuntimeException) {
                // a widget is never worth a crash
            }
        }

        private fun views(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget)
            val prefs = Store.prefs(c)
            val L = Ledger.load(c)
            var big = "Kharcha"
            var small = "Tap + to add an entry"
            if (prefs.getBoolean("hide", false) || prefs.getBoolean("lock", false)) small = "Amounts are hidden"
            else if (L.loaded && L.accounts.isNotEmpty()) {
                val p = Plan.of(L)
                val today = LocalDate.now().toString()
                val spent = L.txs.filter { it.type == "expense" && it.date == today }.fold(BigDecimal.ZERO) { a, t -> a + t.amount }
                val base = if (p.expected) p.income else p.got
                if (base.signum() > 0) {
                    val left = p.safe.add(spent).divide(BigDecimal.valueOf(maxOf(p.daysLeft, 1).toLong()), 0, RoundingMode.HALF_UP).max(BigDecimal.ZERO).subtract(spent)
                    big = L.fmt(left.abs())
                    small = if (left.signum() < 0) "over today's share" else "left to spend today"
                } else { big = L.fmt(spent); small = "spent today" }
            }
            v.setTextViewText(R.id.widget_big, big)
            v.setTextViewText(R.id.widget_small, small)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            v.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags))
            v.setOnClickPendingIntent(R.id.widget_add, PendingIntent.getActivity(c, 2,
                Intent(c, MainActivity::class.java).setAction(ACTION_ADD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags))
            return v
        }
    }
}
