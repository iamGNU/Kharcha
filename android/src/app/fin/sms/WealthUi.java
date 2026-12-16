package app.fin.sms;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Wealth and Goals tabs, "Coming up" on Home, and the forms behind them.
 * Every change goes through MainActivity.queue, like entries do, so it works offline.
 */
final class WealthUi {
    static final String[][] MONEY_TYPES = {{"Bank", "bank"}, {"Cash", "cash"}, {"Card", "card"},
            {"Wallet", "wallet"}, {"Savings", "savings"}, {"Loan", "loan"}, {"Lent out", "receivable"}};
    static final String[][] INVEST_TYPES = {{"Mutual fund", "mf"}, {"Stocks", "stocks"}, {"PPF", "ppf"},
            {"EPF", "epf"}, {"NPS", "nps"}, {"Gold", "gold"}, {"Other", "investment"}};
    static final String[][] REC_KINDS = {{"SIP", "sip"}, {"RD", "rd"}, {"EMI", "emi"}, {"Insurance", "premium"},
            {"Bill", "bill"}, {"Subscription", "subscription"}, {"Salary", "income"}};
    static final String[][] EVERY = {{"Monthly", "monthly"}, {"Quarterly", "quarterly"},
            {"Half-yearly", "half-yearly"}, {"Yearly", "yearly"}};
    static final String[][] POLICY_TYPES = {{"Health", "health"}, {"Term", "term"}, {"Life", "life"},
            {"Vehicle", "vehicle"}, {"Home", "home"}, {"Travel", "travel"}, {"Other", "other"}};
    static final String[][] COMPOUNDING = {{"Quarterly", "quarterly"}, {"Monthly", "monthly"},
            {"Yearly", "yearly"}, {"Simple", "simple"}};

    private final MainActivity a;
    private final Ui u;

    WealthUi(MainActivity a) {
        this.a = a;
        this.u = a.u;
    }

    private Ledger L() { return a.L; }

    private LinearLayout content() { return a.content; }

    // ================================================================ Wealth tab

    void wealthTab() {
        Ledger L = L();
        LinearLayout c = content();
        a.header("Wealth", null);
        if (!L.loaded) {
            a.notLoaded();
            a.phoneSettings();
            return;
        }
        BigDecimal nw = L.netWorth();
        LinearLayout hero = u.card();
        ((LinearLayout.LayoutParams) hero.getLayoutParams()).topMargin = u.dp(8);
        hero.addView(u.tv("Net worth", 13, u.muted));
        LinearLayout big = u.hrow();
        big.setGravity(Gravity.BOTTOM);
        TextView amount = u.big(L.cmp(nw));
        amount.setContentDescription("Net worth " + L.fmt(nw));
        big.addView(amount);
        List<Wealth.Point> hist = series(nw);
        if (hist.size() >= 2) {
            Wealth.Point prev = hist.get(hist.size() - 2);
            BigDecimal diff = nw.subtract(prev.value);
            boolean up = diff.signum() >= 0;
            TextView ch = Ui.medium(u.tv((up ? "▲ " : "▼ ") + L.cmp(diff.abs()), 13, up ? u.good : u.danger));
            ch.setPadding(u.dp(10), u.dp(4), u.dp(10), u.dp(4));
            ch.setBackground(u.rounded(Ui.alpha(up ? u.good : u.danger, 28), u.dp(12), 0));
            ch.setContentDescription((up ? "Up " : "Down ") + L.fmt(diff.abs()) + " since the end of " + monthName(prev.month));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = u.dp(12);
            lp.bottomMargin = u.dp(4);
            big.addView(ch, lp);
        }
        hero.addView(big);
        if (hist.size() >= 3) {
            hero.addView(spark(hist));
            LinearLayout ends = u.hrow();
            ends.addView(u.tv(monthYear(hist.get(0).month), 11, u.muted), Ui.weight(1));
            ends.addView(u.tv("Now", 11, u.muted));
            ends.setPadding(0, u.dp(4), 0, 0);
            hero.addView(ends);
        }
        c.addView(hero);
        allocation();

        List<Ledger.Account> cash = new ArrayList<>(), invest = new ArrayList<>(), fds = new ArrayList<>(),
                owed = new ArrayList<>(), owe = new ArrayList<>();
        for (Ledger.Account x : L.accounts) {
            Wealth.Fd fd = L.w.fd(x.name);
            String cls = x.cls();
            if (fd != null && fd.open()) fds.add(x);
            else if (Wealth.INVEST.contains(cls)) invest.add(x);
            else if ("owed".equals(cls)) { if (x.value.signum() != 0) owed.add(x); }
            else if ("owe".equals(cls)) { if (x.value.signum() != 0) owe.add(x); }
            else cash.add(x);
        }
        section("Cash & bank", cash);
        section("Investments", invest);
        section("Fixed deposits", fds);
        section("Owed to you", owed);
        section("You owe", owe);

        if (!L.w.recs.isEmpty()) {
            BigDecimal investing = BigDecimal.ZERO;
            for (Wealth.Rec r : L.w.recs) {
                if ("transfer".equals(r.type) && Wealth.active(r)) investing = investing.add(Wealth.monthlyAmount(r));
            }
            c.addView(sectionHeader("SIPs & regular payments",
                    investing.signum() > 0 ? L.cmp(investing) + "/mo saved" : ""));
            for (Wealth.Rec r : L.w.recs) c.addView(recRow(r));
        }

        c.addView(sectionHeader("Insurance", ""));
        if (L.w.policies.isEmpty()) {
            TextView t = u.tv("Add your health and term cover to see it here with renewal dates.", 14, u.muted);
            t.setPadding(0, u.dp(4), 0, 0);
            c.addView(t);
        }
        for (Wealth.Policy p : L.w.policies) c.addView(policyRow(p));

        TextView add = u.link("Add account, investment, FD…");
        add.setGravity(Gravity.START);
        add.setPadding(0, u.dp(16), u.dp(12), u.dp(12));
        add.setOnClickListener(v -> addSheet());
        c.addView(add, new LinearLayout.LayoutParams(-2, -2));
        a.phoneSettings();
    }

    /** Month-end net worth from the laptop, with today's figure (including unsynced changes) last. */
    private List<Wealth.Point> series(BigDecimal now) {
        List<Wealth.Point> out = new ArrayList<>(L().w.history);
        String ym = LocalDate.now().toString().substring(0, 7);
        if (!out.isEmpty() && out.get(out.size() - 1).month.equals(ym)) out.remove(out.size() - 1);
        Wealth.Point p = new Wealth.Point();
        p.month = ym;
        p.value = now;
        out.add(p);
        return out;
    }

    /** Net worth month by month. Touch and drag to see any month's figure. */
    private View spark(List<Wealth.Point> pts) {
        final int lineColor = u.accent, faint = (u.accent & 0x00FFFFFF) | 0x22000000;
        View v = new View(a) {
            final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                    label = new Paint(Paint.ANTI_ALIAS_FLAG);
            int scrub = -1;
            float x0, y0;
            boolean dragging;

            float xAt(int i, float w, float pad) { return pts.size() == 1 ? w - pad : i * (w - 2 * pad) / (pts.size() - 1) + pad; }

            int nearest(float x) {
                float w = getWidth(), pad = u.dp(4);
                int best = 0;
                for (int i = 1; i < pts.size(); i++) if (Math.abs(xAt(i, w, pad) - x) < Math.abs(xAt(best, w, pad) - x)) best = i;
                return best;
            }

            @Override
            protected void onDraw(Canvas cv) {
                double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
                for (Wealth.Point p : pts) {
                    lo = Math.min(lo, p.value.doubleValue());
                    hi = Math.max(hi, p.value.doubleValue());
                }
                if (hi - lo < 1) { hi += 1; lo -= 1; }
                float w = getWidth(), h = getHeight(), pad = u.dp(4), top = u.dp(26);
                Path path = new Path(), area = new Path();
                float[] xs = new float[pts.size()], ys = new float[pts.size()];
                for (int i = 0; i < pts.size(); i++) {
                    float x = xAt(i, w, pad);
                    float y = (float) (top + (h - top - pad) * (1 - (pts.get(i).value.doubleValue() - lo) / (hi - lo)));
                    xs[i] = x;
                    ys[i] = y;
                    if (i == 0) { path.moveTo(x, y); area.moveTo(x, h); area.lineTo(x, y); }
                    else { path.lineTo(x, y); area.lineTo(x, y); }
                }
                int last = pts.size() - 1;
                area.lineTo(xs[last], h);
                area.close();
                fill.setColor(faint);
                cv.drawPath(area, fill);
                line.setStyle(Paint.Style.STROKE);
                line.setStrokeWidth(u.dp(2));
                line.setStrokeJoin(Paint.Join.ROUND);
                line.setColor(lineColor);
                cv.drawPath(path, line);
                int show = scrub >= 0 ? scrub : last;
                if (scrub >= 0) {                              // a marker line from the label down to the point
                    line.setStrokeWidth(Math.max(1, u.dp(1)));
                    line.setColor(u.muted);
                    cv.drawLine(xs[show], top - u.dp(2), xs[show], h, line);
                }
                line.setStyle(Paint.Style.FILL);
                line.setColor(u.surface);
                cv.drawCircle(xs[show], ys[show], u.dp(5.5f), line);
                line.setColor(lineColor);
                cv.drawCircle(xs[show], ys[show], u.dp(4), line);
                if (scrub < 0) return;
                Wealth.Point pt = pts.get(show);
                String txt = monthName(pt.month) + " · " + L().cmp(pt.value);
                label.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12,
                        getResources().getDisplayMetrics()));
                label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                float tw = label.measureText(txt), bw = tw + u.dp(16), bh = u.dp(22);
                float bx = Math.max(0, Math.min(w - bw, xs[show] - bw / 2));
                label.setColor(u.soft);
                cv.drawRoundRect(new android.graphics.RectF(bx, 0, bx + bw, bh), bh / 2, bh / 2, label);
                label.setColor(u.text);
                Paint.FontMetrics fm = label.getFontMetrics();
                cv.drawText(txt, bx + u.dp(8), bh / 2 - (fm.ascent + fm.descent) / 2, label);
            }

            @Override
            public boolean onTouchEvent(android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        x0 = e.getX();
                        y0 = e.getY();
                        dragging = false;
                        scrub = nearest(e.getX());
                        invalidate();
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:    // sideways is ours; up and down still scrolls
                        if (!dragging && Math.abs(e.getX() - x0) > u.dp(8) && Math.abs(e.getX() - x0) > Math.abs(e.getY() - y0)) {
                            dragging = true;
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        if (dragging && scrub != nearest(e.getX())) {
                            scrub = nearest(e.getX());
                            invalidate();
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        performClick();
                        postDelayed(() -> { scrub = -1; invalidate(); }, 2500);   // leave it up long enough to read
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        scrub = -1;
                        invalidate();
                        return true;
                    default:
                        return true;
                }
            }

            @Override
            public boolean performClick() {
                return super.performClick();
            }
        };
        StringBuilder desc = new StringBuilder("Net worth by month: ");
        for (int i = 0; i < pts.size(); i++) {
            desc.append(monthName(pts.get(i).month)).append(' ').append(L().cmp(pts.get(i).value)).append(i + 1 < pts.size() ? ", " : "");
        }
        v.setContentDescription(desc.toString());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, u.dp(110));
        lp.topMargin = u.dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    int classColor(String cls) {
        switch (cls) {
            case "equity": return u.blue;
            case "debt": return u.orange;
            case "cash": return u.aqua;
            default: return u.night ? 0xFF6E7681 : 0xFFAFB8C1;      // gold: grey keeps the three hues apart
        }
    }

    /** What you own, by kind: a donut with the share of each. */
    private void allocation() {
        Map<String, BigDecimal> al = L().w.allocation();
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal v : al.values()) total = total.add(v);
        if (total.signum() <= 0) return;
        List<Gfx.Seg> segs = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : al.entrySet()) {
            if (e.getValue().signum() <= 0) continue;
            segs.add(new Gfx.Seg(Wealth.CLASS_LABEL.get(e.getKey()).replace(" & bank", ""), e.getValue().doubleValue(),
                    classColor(e.getKey()), false));
        }
        LinearLayout card = u.card();
        card.addView(Ui.medium(u.tv("What you own", 16, u.text)));
        final double all = total.doubleValue();
        java.util.function.Function<Gfx.Seg, String> pct = sg -> {
            double v = sg.value / all * 100;
            return v > 0 && v < 1 ? "<1%" : Math.round(v) + "%";
        };
        LinearLayout row = a.g.donut(segs, 116, 14, a.g.centerText(null, L().cmp(total), u.text, "in all"),
                sg -> a.g.centerText(sg.label, L().cmp(sg.value), u.text, pct.apply(sg) + " of all"), pct, null);
        row.setPadding(0, u.dp(12), 0, u.dp(2));
        card.addView(row);
        content().addView(card);
    }

    private View sectionHeader(String title, String right) {
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(24), 0, u.dp(4));
        r.addView(u.tv(title, 13, u.muted), Ui.weight(1));
        if (!right.isEmpty()) r.addView(u.tv(right, 13, u.muted));
        return r;
    }

    private void section(String title, List<Ledger.Account> list) {
        if (list.isEmpty()) return;
        BigDecimal total = BigDecimal.ZERO;
        for (Ledger.Account x : list) total = total.add(x.value);
        content().addView(sectionHeader(title, list.size() > 1 ? L().cmp(total) : ""));
        for (Ledger.Account x : list) content().addView(accountRow(x));
    }

    private View accountRow(Ledger.Account x) {
        Ledger L = L();
        LinearLayout r = row(v -> accountPage(x));
        String cls = x.cls();
        Wealth.Fd fd = L.w.fd(x.name);
        String sub;
        if (fd != null && fd.open()) {
            sub = Ledger.plain(fd.rate) + "%" + (fd.maturity.isEmpty() ? "" : " · matures " + shortDate(fd.maturity));
        } else if (Wealth.INVEST.contains(cls)) {
            sub = typeLabel(x.type) + (x.valuedOn.isEmpty() ? " · tap to add today's value" : " · value from " + shortDate(x.valuedOn));
        } else {
            sub = x.type.isEmpty() || x.type.equalsIgnoreCase(x.name) ? "" : typeLabel(x.type);
        }
        r.addView(a.g.avatar(fd != null && fd.open() ? "🔒" : Gfx.accountEmoji(x.type), x.name, 36));
        r.addView(twoLines(x.name, sub), Ui.weight(1));
        LinearLayout right = u.vcol();
        right.setGravity(Gravity.END);
        TextView val = u.tv(L.cmp(x.value), 15, x.value.signum() < 0 ? u.danger : u.text);
        val.setContentDescription(L.fmt(x.value));
        val.setGravity(Gravity.END);
        right.addView(val);
        BigDecimal gain = x.value.subtract(x.invested);
        if (Wealth.INVEST.contains(cls) && x.invested.signum() > 0 && gain.signum() != 0) {
            TextView g = u.tv(gainText(x), 13, gain.signum() > 0 ? u.good : u.danger);
            g.setGravity(Gravity.END);
            right.addView(g);
        }
        right.setPadding(u.dp(12), 0, 0, 0);
        r.addView(right);
        return r;
    }

    private String gainText(Ledger.Account x) {
        BigDecimal gain = x.value.subtract(x.invested);
        BigDecimal pct = gain.multiply(BigDecimal.valueOf(100)).divide(x.invested, 1, RoundingMode.HALF_UP);
        return (gain.signum() >= 0 ? "+" : "−") + pct.abs().toPlainString() + "%";
    }

    private View recRow(Wealth.Rec r) {
        Ledger L = L();
        LinearLayout row = row(v -> recForm(r, null, null));
        LocalDate next = L.w.nextDue(r, LocalDate.now());
        String route = "transfer".equals(r.type) ? r.account + " → " + r.to : r.category + " · " + r.account;
        String sub = everyLabel(r.every) + " · " + route
                + (next == null ? " · ended" : " · next " + shortDate(next.toString()))
                + (r.pending() ? " · not synced" : "");
        row.addView(a.g.avatar(Gfx.recEmoji(r.kind), r.name, 36));
        row.addView(twoLines(r.name, sub), Ui.weight(1));
        TextView amt = u.tv(a.signed("income".equals(r.type) ? "income" : "transfer".equals(r.type) ? "transfer" : "expense", r.amount),
                15, "income".equals(r.type) ? u.good : u.text);
        amt.setPadding(u.dp(12), 0, 0, 0);
        row.addView(amt);
        return row;
    }

    private View policyRow(Wealth.Policy p) {
        LinearLayout row = row(v -> policyForm(p));
        StringBuilder sub = new StringBuilder(labelOf(POLICY_TYPES, p.type));
        if (!p.insurer.isEmpty()) sub.append(" · ").append(p.insurer);
        if (!p.renews.isEmpty()) sub.append(" · renews ").append(shortDate(p.renews));
        if (p.pending()) sub.append(" · not synced");
        row.addView(a.g.avatar(Gfx.policyEmoji(p.type), p.name, 36));
        row.addView(twoLines(p.name, sub.toString()), Ui.weight(1));
        LinearLayout right = u.vcol();
        right.setGravity(Gravity.END);
        right.setPadding(u.dp(12), 0, 0, 0);
        right.addView(u.tv(shortMoney(p.cover.doubleValue()), 15, u.text));
        right.addView(u.tv("cover", 13, u.muted));
        row.addView(right);
        return row;
    }

    // ================================================================ Home: coming up

    void comingUp() {
        Ledger L = L();
        if (!L.loaded) return;
        List<Wealth.Due> due = L.w.due(30);
        LinearLayout c = content();
        if (due.isEmpty()) {
            if (!L.w.recs.isEmpty() || Store.flag(a, "coming_up_hint_hidden")) return;
            LinearLayout card = u.card();
            card.addView(Ui.medium(u.tv("Coming up", 16, u.text)));
            TextView t = u.link("Add your SIPs, EMIs and bills to see what's due");
            t.setGravity(Gravity.START);
            t.setPadding(0, u.dp(8), u.dp(8), 0);
            t.setOnClickListener(v -> recForm(null, null, null));
            card.addView(t, new LinearLayout.LayoutParams(-2, -2));
            c.addView(card);
            return;
        }
        LinearLayout card = u.card();
        card.addView(Ui.medium(u.tv("Coming up", 16, u.text)));
        for (Wealth.Due d : due) card.addView(dueRow(d));
        c.addView(card);
    }

    private View dueRow(Wealth.Due d) {
        Ledger L = L();
        LinearLayout row = row(v -> dueDialog(d));
        LocalDate when = Wealth.date(d.date);
        row.addView(a.g.dateTile(d.date, d.overdue));
        long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), when);
        String whenText = d.overdue ? "Overdue" : days == 0 ? "Today" : days == 1 ? "Tomorrow"
                : days < 7 ? when.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault()) : "";
        String detail = "";
        if (d.rec != null) detail = "transfer".equals(d.rec.type) ? d.rec.account + " → " + d.rec.to : d.rec.account;
        LinearLayout left = u.vcol();
        TextView name = u.tv(d.name, 15, u.text);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        TextView sub = u.tv(whenText + (whenText.isEmpty() || detail.isEmpty() ? "" : " · ") + detail, 13,
                d.overdue ? u.danger : !when.isAfter(LocalDate.now()) ? u.accent : u.muted);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(sub);
        row.addView(left, Ui.weight(1));
        TextView amt = u.tv(d.amount == null ? "" : L.fmt(d.amount), 15, u.text);
        amt.setPadding(u.dp(10), 0, 0, 0);
        row.addView(amt);
        // A button only for what needs doing now; later items are a tap on the row away.
        if (when.isAfter(LocalDate.now().plusDays(3))) return row;
        amt.setPadding(u.dp(10), 0, u.dp(10), 0);
        String act = d.rec != null ? ("income".equals(d.rec.type) ? "Got it" : "Paid") : d.fd != null ? "Close" : "Renewed";
        TextView pill = pill(act);
        pill.setOnClickListener(v -> {
            if (d.rec != null) markPaid(d, false, null);
            else if (d.fd != null) closeFdDialog(d.fd);
            else policyForm(d.policy);
        });
        row.addView(pill);
        return row;
    }

    private TextView pill(String s) {
        TextView t = Ui.medium(u.tv(s, 13, u.accent));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(u.dp(34));
        t.setMinWidth(u.dp(64));
        t.setPadding(u.dp(12), u.dp(4), u.dp(12), u.dp(4));
        t.setBackground(u.pressable(u.tint, u.dp(17), 0));
        t.setClickable(true);
        return t;
    }

    private void dueDialog(Wealth.Due d) {
        Ledger L = L();
        if (d.rec != null) {
            boolean income = "income".equals(d.rec.type);
            String[] items = {(income ? "Received " : "Paid ") + L.fmt(d.amount), income ? "Received a different amount" : "Paid a different amount",
                    "Skip this one", "Edit " + d.rec.name};
            new AlertDialog.Builder(a).setTitle(d.name + " · " + (d.overdue ? "overdue since " : "") + shortDate(d.date))
                    .setItems(items, (dlg, w) -> {
                        if (w == 0) markPaid(d, false, null);
                        else if (w == 1) amountDialog(income ? "How much came in?" : "How much did you pay?", d.amount,
                                v -> markPaid(d, false, v));
                        else if (w == 2) markPaid(d, true, null);
                        else recForm(d.rec, null, null);
                    }).show();
        } else if (d.fd != null) {
            Ledger.Account acc = L.account(d.fd.account);
            new AlertDialog.Builder(a).setTitle(d.name + " · " + shortDate(d.date))
                    .setItems(new String[]{"Close it and move the money", "See details"}, (dlg, w) -> {
                        if (w == 0) closeFdDialog(d.fd);
                        else if (acc != null) accountPage(acc);
                    }).show();
        } else {
            policyForm(d.policy);
        }
    }

    private void markPaid(Wealth.Due d, boolean skip, BigDecimal amount) {
        Ledger L = L();
        Wealth.Rec r = d.rec;
        BigDecimal amt = amount != null ? amount : r.amount;
        String verb = skip ? "Skip " : "income".equals(r.type) ? "Received " : "Paid ";
        if (r.pending()) {
            if (skip) {
                toast("Skipping works once " + r.name + " has reached your laptop.");
                return;
            }
            // The laptop matches this entry to the instalment by its accounts and amount.
            String when = Wealth.date(d.date).isAfter(LocalDate.now()) ? LocalDate.now().toString() : d.date;
            a.queue("add", MainActivity.fields("type", r.type, "amount", Ledger.plain(amt), "account", r.account,
                    "to", r.to, "category", r.category, "description", r.name, "date", when), verb + r.name + " " + L.fmt(amt));
            return;
        }
        JSONObject f = MainActivity.fields("id", r.id);
        if (skip) MainActivity.put(f, "skip", true);
        if (amount != null) MainActivity.put(f, "amount", Ledger.plain(amount));
        a.queue("recur_paid", f, verb + r.name + (skip ? "" : " " + L.fmt(amt)));
    }

    // ================================================================ adding things

    void addSheet() {
        if (!ready()) return;
        String[] items = {"Bank, cash, card or loan account", "Investment: mutual fund, stocks, PPF…",
                "Fixed deposit", "SIP, EMI, bill or salary", "Insurance policy", "Goal"};
        new AlertDialog.Builder(a).setTitle("Add")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: a.openAccountForm(); break;
                        case 1: investForm(); break;
                        case 2: fdForm(null, null); break;
                        case 3: recForm(null, null, null); break;
                        case 4: policyForm(null); break;
                        default: goalForm(null);
                    }
                }).show();
    }

    private boolean ready() {
        if (L() != null && L().loaded) return true;
        new AlertDialog.Builder(a).setMessage("Sync with your laptop once at home first, so the app knows your accounts.")
                .setPositiveButton("OK", null).show();
        return false;
    }

    // ---------------------------------------------------------------- one account

    void accountPage(Ledger.Account x) {
        Ledger L = L();
        LinearLayout b = a.openPage(x.name);
        Wealth.Fd fd = L.w.fd(x.name);
        String cls = x.cls();
        b.addView(a.spaced(u.tv(fd != null && fd.open() ? "Fixed deposit" : typeLabel(x.type), 14, u.muted), 8));
        b.addView(u.big(L.fmt(x.value)));
        if (fd != null && fd.open()) {
            kv(b, "Deposited", L.fmt(fd.principal));
            kv(b, "Interest", Ledger.plain(fd.rate) + "% a year, " + labelOf(COMPOUNDING, fd.compounding).toLowerCase(Locale.ROOT));
            kv(b, "Started", longDate(fd.start));
            if (!fd.maturity.isEmpty()) {
                kv(b, "Matures", longDate(fd.maturity));
                kv(b, "At maturity", L.fmt(L.w.maturityValue(fd)));
            }
            kv(b, "Interest so far", L.fmt(x.value.subtract(x.balance)));
            TextView close = u.primary("Close this FD");
            close.setOnClickListener(v -> closeFdDialog(fd));
            b.addView(close);
            TextView edit = u.secondary("Edit details");
            edit.setOnClickListener(v -> fdForm(fd, null));
            b.addView(edit);
        } else if (Wealth.INVEST.contains(cls)) {
            kv(b, "You put in", L.fmt(x.invested));
            BigDecimal gain = x.value.subtract(x.invested);
            if (x.invested.signum() > 0) {
                TextView g = kv(b, "Gain", (gain.signum() >= 0 ? "+" : "−") + L.fmt(gain.abs()) + "  " + gainText(x));
                g.setTextColor(gain.signum() >= 0 ? u.good : u.danger);
            }
            kv(b, "Value", x.valuedOn.isEmpty() ? "Not updated yet" : "as of " + longDate(x.valuedOn));
            TextView up = u.primary("Update value");
            up.setOnClickListener(v -> valueDialog(x));
            b.addView(up);
        }
        List<Wealth.Rec> recs = new ArrayList<>();
        for (Wealth.Rec r : L.w.recs) if (r.account.equals(x.name) || r.to.equals(x.name)) recs.add(r);
        if (!recs.isEmpty()) {
            b.addView(u.label("Regular payments"));
            for (Wealth.Rec r : recs) b.addView(recRow(r));
        }
        if (Wealth.INVEST.contains(cls) && fd == null) {
            TextView sip = u.link("Add a SIP into " + x.name);
            sip.setGravity(Gravity.START);
            sip.setPadding(0, u.dp(12), u.dp(12), u.dp(4));
            sip.setOnClickListener(v -> recForm(null, "sip", x.name));
            b.addView(sip, new LinearLayout.LayoutParams(-2, -2));
        }
        TextView entries = u.secondary("See entries");
        entries.setOnClickListener(v -> {
            a.accountFilter = x.name;
            a.query = "";
            a.selectTab(MainActivity.ACTIVITY);
        });
        b.addView(entries);
        LinearLayout links = u.hrow();
        links.setPadding(0, u.dp(8), 0, 0);
        TextView type = u.link("Change type");
        type.setOnClickListener(v -> typeDialog(x));
        links.addView(type);
        if (fd == null && ("cash".equals(cls) || "debt".equals(cls)) && !"cash".equals(x.type)) {
            TextView mk = u.link("It's an FD");
            mk.setOnClickListener(v -> fdForm(null, x.name));
            links.addView(mk);
        }
        b.addView(links);
    }

    private TextView kv(LinearLayout b, String k, String v) {
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(10), 0, u.dp(10));
        r.addView(u.tv(k, 15, u.muted), Ui.weight(1));
        TextView t = u.tv(v, 15, u.text);
        t.setGravity(Gravity.END);
        r.addView(t, Ui.weight(1.4f));
        b.addView(r);
        b.addView(u.divider());
        return t;
    }

    private void valueDialog(Ledger.Account x) {
        amountDialog("What is " + x.name + " worth today?", x.value, v -> {
            a.queue("value", MainActivity.fields("account", x.name, "value", Ledger.plain(v)),
                    x.name + " worth " + L().fmt(v));
            a.closeAllPages();
            Ledger.Account fresh = L().account(x.name);
            if (fresh != null) accountPage(fresh);
        });
    }

    private void typeDialog(Ledger.Account x) {
        List<String[]> all = new ArrayList<>(Arrays.asList(MONEY_TYPES));
        all.addAll(Arrays.asList(INVEST_TYPES));
        all.add(new String[]{"Fixed deposit", "fd"});
        all.add(new String[]{"Recurring deposit", "rd"});
        String[] labels = new String[all.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = all.get(i)[0];
        new AlertDialog.Builder(a).setTitle(x.name + " is a…")
                .setItems(labels, (d, w) -> {
                    a.closeAllPages();
                    a.queue("account_type", MainActivity.fields("name", x.name, "type", all.get(w)[1]),
                            x.name + " is a " + labels[w]);
                }).show();
    }

    private void closeFdDialog(Wealth.Fd fd) {
        List<String> names = new ArrayList<>();
        for (Ledger.Account x : L().accounts) {
            Wealth.Fd other = L().w.fd(x.name);
            if (!x.closed && !x.name.equals(fd.account) && (other == null || !other.open())) names.add(x.name);
        }
        String[] items = names.toArray(new String[0]);
        new AlertDialog.Builder(a).setTitle("Where does the money go?")
                .setItems(items, (d, w) -> {
                    a.closeAllPages();
                    a.queue("fd_close", MainActivity.fields("name", fd.account, "to", items[w]),
                            "Close " + fd.account + " into " + items[w]);
                }).show();
    }

    // ---------------------------------------------------------------- forms

    /** Mutable bits of a form, so lambdas can change them. */
    private static final class S {
        String kind = "", every = "monthly", account = "", to = "", start = "", end = "", type = "", comp = "quarterly";
        final Set<String> picked = new LinkedHashSet<>();
    }

    private void investForm() {
        Ledger L = L();
        LinearLayout b = a.openPage("New investment");
        S s = new S();
        s.type = "mf";
        b.addView(u.label("Type"));
        b.addView(pairs(INVEST_TYPES, () -> s.type, v -> s.type = v));
        EditText name = labeled(b, "Name", u.field("e.g. Zerodha, Parag Parikh Flexi Cap"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText put = labeled(b, "Money you've put in so far", money("0"));
        EditText worth = labeled(b, "What it's worth today", money("Same as above"));
        hint(b, "Update the value now and then from your app or statement. Kharcha works out the gain.");
        TextView err = error(b);
        TextView save = u.primary("Add investment");
        b.addView(save);
        focus(name);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            BigDecimal in = orZero(Ledger.parse(put.getText().toString()));
            BigDecimal now = Ledger.parse(worth.getText().toString());
            if (n.isEmpty()) { err.setText("Give it a name."); return; }
            if (L.account(n) != null) { err.setText("You already have an account called " + L.account(n).name + "."); return; }
            a.closeAllPages();
            Store.addOp(a, "account_add", MainActivity.fields("name", n, "type", s.type, "opening", Ledger.plain(in)), "New investment " + n);
            if (now != null && now.compareTo(in) != 0) {
                Store.addOp(a, "value", MainActivity.fields("account", n, "value", Ledger.plain(now)), n + " worth " + L.fmt(now));
            }
            a.changed();
            new AlertDialog.Builder(a).setMessage("Do you put money into " + n + " every month?")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Add a SIP", (d, w) -> recForm(null, "sip", n)).show();
        });
    }

    /** SIP, RD, EMI, premium, bill, subscription or salary. */
    void recForm(Wealth.Rec edit, String kindPreset, String toPreset) {
        if (!ready()) return;
        Ledger L = L();
        LinearLayout b = a.openPage(edit != null ? edit.name : "Regular payment");
        List<String> names = L.accountNames();
        S s = new S();
        LocalDate next = edit == null ? null : L.w.nextDue(edit, LocalDate.now());
        if (edit != null) {
            s.kind = edit.kind.isEmpty() ? ("transfer".equals(edit.type) ? "sip" : "bill") : edit.kind;
            s.every = edit.every;
            s.account = edit.account;
            s.to = edit.to;
            s.start = next != null ? next.toString() : edit.start;
            s.end = edit.end;
        } else {
            s.kind = kindPreset != null ? kindPreset : "sip";
            s.to = toPreset != null ? toPreset : "";
            s.account = L.defaultAccount.isEmpty() && !names.isEmpty() ? names.get(0) : L.defaultAccount;
            for (Ledger.Account x : L.accounts) {          // SIPs and bills are usually paid from the bank
                if ("bank".equals(x.type)) { s.account = x.name; break; }
            }
            s.start = LocalDate.now().toString();
        }
        final String firstStart = s.start;
        if (labelOf(REC_KINDS, s.kind).equals(s.kind)) s.kind = "bill";

        LinearLayout kinds = u.vcol();
        b.addView(u.label("What is it"));
        b.addView(kinds);
        EditText name = labeled(b, "Name", u.field(""));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText amount = labeled(b, "Amount", money(L.currency + "0"));
        if (edit != null) {
            name.setText(edit.name);
            amount.setText(Ledger.plain(edit.amount));
        }
        b.addView(u.label("How often"));
        b.addView(pairs(EVERY, () -> s.every, v -> s.every = v));
        b.addView(u.label(edit != null ? "Next date" : "First date"));
        b.addView(dateChips(() -> s.start, v -> s.start = v, false));
        LinearLayout dyn = u.vcol();
        b.addView(dyn);
        EditText category = u.field("Category");
        category.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        if (edit != null) category.setText(edit.category);

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            boolean income = "income".equals(s.kind);
            boolean transfer = "sip".equals(s.kind) || "rd".equals(s.kind) || "emi".equals(s.kind);
            name.setHint(hintFor(s.kind));
            dyn.removeAllViews();
            if (!transfer) {
                String cur = category.getText().toString().trim();
                if (cur.isEmpty() || isDefaultCategory(cur)) category.setText(L.matchCategory(defaultCategory(s.kind)));
                dyn.addView(u.label("Category"));
                ((LinearLayout.LayoutParams) category.getLayoutParams()).topMargin = 0;
                if (category.getParent() != null) ((LinearLayout) category.getParent()).removeView(category);
                dyn.addView(category);
            }
            dyn.addView(u.label(income ? "Comes into" : "Paid from"));
            dyn.addView(a.chipRow(names, () -> s.account, v -> s.account = v));
            if (transfer) {
                List<String> targets = new ArrayList<>();
                for (Ledger.Account x : L.accounts) {
                    if (x.closed) continue;
                    String cls = x.cls();
                    boolean loan = "owe".equals(cls);
                    if ("emi".equals(s.kind) ? loan : !loan && !"owed".equals(cls)) targets.add(x.name);
                }
                if (!"emi".equals(s.kind)) targets.sort((p1, p2) -> rank(L.account(p1)) - rank(L.account(p2)));
                if ("emi".equals(s.kind)) {
                    dyn.addView(u.label("Loan account (optional)"));
                    if (targets.isEmpty()) {
                        TextView t = u.tv("No loan accounts. The EMI will count as spending.", 13, u.muted);
                        t.setPadding(0, u.dp(4), 0, 0);
                        dyn.addView(t);
                    }
                } else {
                    dyn.addView(u.label("Goes into"));
                }
                if (!targets.isEmpty()) dyn.addView(a.chipRow(targets, () -> s.to, v -> s.to = v.equals(s.to) && "emi".equals(s.kind) ? "" : v));
            }
        };
        List<String> kindLabels = new ArrayList<>();
        for (String[] k : REC_KINDS) kindLabels.add(k[0]);
        HorizontalScrollView kindRow = a.chipRow(kindLabels, () -> labelOf(REC_KINDS, s.kind), v -> {
            String k = valueOf(REC_KINDS, v);
            if (k.equals(s.kind)) return;
            s.kind = k;
            if (!"sip".equals(k) && !"rd".equals(k) && !"emi".equals(k)) s.to = "";
            rebuild[0].run();
        });
        kinds.addView(kindRow);
        rebuild[0].run();

        b.addView(u.label("Ends"));
        b.addView(endChips(() -> s.end, v -> s.end = v));

        TextView err = error(b);
        TextView save = u.primary("Save");
        b.addView(save);
        if (edit != null) b.addView(removeLink("Stop tracking " + edit.name, () -> {
            if (edit.pending()) {
                Store.removeOps(a, Collections.singleton(edit.opId));
                a.changed();
            } else {
                a.queue("recur_remove", MainActivity.fields("id", edit.id), "Stop " + edit.name);
            }
        }));
        if (edit == null) focus(name);

        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            BigDecimal amt = Ledger.parse(amount.getText().toString());
            boolean transfer = "sip".equals(s.kind) || "rd".equals(s.kind) || ("emi".equals(s.kind) && !s.to.isEmpty());
            String type = transfer ? "transfer" : "income".equals(s.kind) ? "income" : "expense";
            String cat = category.getText().toString().trim();
            String e = null;
            if (n.isEmpty()) e = "Give it a name.";
            else if (amt == null || amt.signum() <= 0) e = "Enter the amount.";
            else if (s.account.isEmpty()) e = "Pick the account.";
            else if (transfer && s.to.isEmpty()) e = "Pick where the money goes.";
            else if (transfer && s.to.equalsIgnoreCase(s.account)) e = "From and to are the same account.";
            else if (!transfer && cat.isEmpty()) e = "Pick a category.";
            else if (!s.end.isEmpty() && s.end.compareTo(s.start) < 0) e = "It ends before it starts.";
            if (e != null) { err.setText(e); return; }
            boolean moved = edit == null || !s.start.equals(firstStart);
            JSONObject f = MainActivity.fields("name", n, "amount", Ledger.plain(amt), "every", s.every,
                    "account", s.account, "to", transfer ? s.to : "", "type", type,
                    "category", transfer ? "" : cat, "kind", s.kind, "end", s.end);
            if (moved) {
                MainActivity.put(f, "start", s.start);
                MainActivity.put(f, "day", String.valueOf(Wealth.date(s.start).getDayOfMonth()));
            } else {
                MainActivity.put(f, "start", edit.start);
                MainActivity.put(f, "day", String.valueOf(edit.day));
            }
            String label = n + " " + L.fmt(amt) + " " + everyLabel(s.every).toLowerCase(Locale.ROOT);
            a.closeAllPages();
            if (edit != null && edit.pending()) {
                Store.updateOp(a, edit.opId, f, label);
                a.changed();
            } else {
                if (edit != null) MainActivity.put(f, "id", edit.id);
                if (edit != null && !edit.policy.isEmpty()) MainActivity.put(f, "policy", edit.policy);
                a.queue("recur_save", f, label);
            }
            a.askNotifications();
        });
    }

    /** Where SIPs usually go: investments, then savings and FDs, then everything else. */
    private static int rank(Ledger.Account x) {
        if (x == null) return 9;
        String cls = x.cls();
        if ("equity".equals(cls) || "gold".equals(cls)) return 0;
        if ("debt".equals(cls)) return 1;
        if ("savings".equals(x.type)) return 2;
        return 3;
    }

    private static String hintFor(String kind) {
        switch (kind) {
            case "sip": return "e.g. Nifty 50 index fund";
            case "rd": return "e.g. Post office RD";
            case "emi": return "e.g. Phone EMI";
            case "premium": return "e.g. Term plan premium";
            case "subscription": return "e.g. Netflix";
            case "income": return "e.g. Salary";
            default: return "e.g. Rent, Electricity";
        }
    }

    private static String defaultCategory(String kind) {
        switch (kind) {
            case "premium": return "Insurance";
            case "subscription": return "Subscriptions";
            case "emi": return "EMI";
            case "income": return "Salary";
            default: return "Bills";
        }
    }

    private static boolean isDefaultCategory(String c) {
        for (String k : new String[]{"premium", "subscription", "emi", "income", "bill"}) {
            if (defaultCategory(k).equalsIgnoreCase(c)) return true;
        }
        return false;
    }

    /** New FD, edit one, or (attachName) turn an existing account into an FD. */
    void fdForm(Wealth.Fd edit, String attachName) {
        if (!ready()) return;
        Ledger L = L();
        LinearLayout b = a.openPage(edit != null ? edit.account : attachName != null ? attachName : "New fixed deposit");
        S s = new S();
        s.start = edit != null ? edit.start : LocalDate.now().toString();
        s.end = edit != null ? edit.maturity : LocalDate.now().plusYears(1).toString();
        s.comp = edit != null ? edit.compounding : "quarterly";
        boolean isNew = edit == null && attachName == null;
        EditText name = null;
        if (isNew) {
            name = labeled(b, "Name", u.field("e.g. SBI FD 2027"));
            name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        }
        EditText principal = labeled(b, "Amount deposited", money(L.currency + "0"));
        EditText rate = labeled(b, "Interest, % a year", money("e.g. 7.1"));
        if (edit != null) {
            principal.setText(Ledger.plain(edit.principal));
            rate.setText(Ledger.plain(edit.rate));
        } else if (attachName != null && L.account(attachName) != null) {
            principal.setText(Ledger.plain(L.account(attachName).balance));
        }
        TextView preview = u.tv("", 14, u.muted);
        Runnable update = () -> {
            Wealth.Fd f = new Wealth.Fd();
            f.principal = orZero(Ledger.parse(principal.getText().toString()));
            f.rate = orZero(Ledger.parse(rate.getText().toString()));
            f.start = s.start;
            f.maturity = s.end;
            f.compounding = s.comp;
            preview.setText(f.principal.signum() > 0 && f.rate.signum() > 0 && !s.end.isEmpty()
                    ? "Gets you " + L.fmt(Wealth.fdValue(f, Wealth.date(s.end))) + " on " + longDate(s.end) : "");
        };
        HorizontalScrollView[] term = new HorizontalScrollView[1];
        b.addView(u.label("Started"));
        b.addView(dateChips(() -> s.start, v -> {
            for (int y : new int[]{1, 2, 3, 5}) {      // keep "2 years" meaning 2 years from the new start
                if (Wealth.date(s.start).plusYears(y).toString().equals(s.end)) s.end = Wealth.date(v).plusYears(y).toString();
            }
            s.start = v;
            ((Runnable) term[0].getTag()).run();
            update.run();
        }, true));
        b.addView(u.label("Matures"));
        term[0] = termChips(() -> s.start, () -> s.end, v -> { s.end = v; update.run(); });
        b.addView(term[0]);
        b.addView(u.label("Interest is added"));
        b.addView(pairs(COMPOUNDING, () -> s.comp, v -> { s.comp = v; update.run(); }));
        if (isNew) {
            b.addView(u.label("Paid from"));
            List<String> from = new ArrayList<>();
            for (String n : L.accountNames()) if ("cash".equals(L.account(n).cls())) from.add(n);
            from.add("Already set aside");
            b.addView(a.chipRow(from, () -> s.account, v -> s.account = v));
        }
        preview.setPadding(0, u.dp(16), 0, 0);
        b.addView(preview);
        principal.addTextChangedListener(new MainActivity.Watcher(t -> update.run()));
        rate.addTextChangedListener(new MainActivity.Watcher(t -> update.run()));
        update.run();
        TextView err = error(b);
        TextView save = u.primary("Save");
        b.addView(save);
        if (name != null) focus(name);
        final EditText nameField = name;
        save.setOnClickListener(v -> {
            String n = nameField != null ? nameField.getText().toString().trim() : edit != null ? edit.account : attachName;
            BigDecimal p = Ledger.parse(principal.getText().toString()), r = Ledger.parse(rate.getText().toString());
            String e = null;
            if (n.isEmpty()) e = "Give the FD a name.";
            else if (isNew && L.account(n) != null) e = "You already have an account called " + L.account(n).name + ".";
            else if (p == null || p.signum() <= 0) e = "Enter the amount deposited.";
            else if (r == null || r.signum() <= 0) e = "Enter the interest rate.";
            else if (s.end.compareTo(s.start) <= 0) e = "It must mature after it starts.";
            else if (isNew && s.account.isEmpty()) e = "Pick where the money came from.";
            if (e != null) { err.setText(e); return; }
            JSONObject f = MainActivity.fields("name", n, "principal", Ledger.plain(p), "rate", Ledger.plain(r),
                    "start", s.start, "maturity", s.end, "compounding", s.comp);
            if (isNew && !"Already set aside".equals(s.account)) MainActivity.put(f, "source", s.account);
            if (!isNew) MainActivity.put(f, "attach", true);
            a.closeAllPages();
            a.queue("fd_save", f, (isNew ? "New FD " : "FD ") + n + " " + L.fmt(p));
            a.askNotifications();
        });
    }

    void policyForm(Wealth.Policy edit) { policyForm(edit, "health"); }

    void policyForm(Wealth.Policy edit, String type) {
        if (!ready()) return;
        Ledger L = L();
        LinearLayout b = a.openPage(edit != null ? edit.name : "Insurance policy");
        S s = new S();
        s.type = edit != null ? edit.type : type;
        s.every = edit != null ? edit.every : "yearly";
        s.start = edit != null ? edit.renews : "";
        Wealth.Rec linked = null;
        if (edit != null) for (Wealth.Rec r : L.w.recs) if (r.policy.equals(edit.key())) linked = r;
        s.account = linked != null ? linked.account : edit == null ? (L.defaultAccount.isEmpty() ? "" : L.defaultAccount) : "";
        EditText name = labeled(b, "Name", u.field("e.g. Family health cover"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        b.addView(u.label("Type"));
        b.addView(pairs(POLICY_TYPES, () -> s.type, v -> s.type = v));
        EditText insurer = labeled(b, "Insurer", u.field("e.g. Star Health (optional)"));
        insurer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText cover = labeled(b, "Cover (sum insured)", money(L.currency + "0"));
        EditText premium = labeled(b, "Premium", money(L.currency + "0"));
        b.addView(u.label("Premium is paid"));
        b.addView(pairs(EVERY, () -> s.every, v -> s.every = v));
        b.addView(u.label("Next renewal"));
        b.addView(dateChips(() -> s.start, v -> s.start = v, false));
        b.addView(u.label("Premium paid from"));
        List<String> from = new ArrayList<>(L.accountNames());
        b.addView(a.chipRow(from, () -> s.account, v -> s.account = v.equals(s.account) ? "" : v));
        hint(b, "Kharcha reminds you before it renews and lists the premium under Coming up.");
        EditText members = labeled(b, "Who is covered", u.field("e.g. Self, Mother (optional)"));
        members.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText number = labeled(b, "Policy number", u.field("Optional"));
        if (edit != null) {
            name.setText(edit.name);
            insurer.setText(edit.insurer);
            if (edit.cover.signum() > 0) cover.setText(Ledger.plain(edit.cover));
            if (edit.premium.signum() > 0) premium.setText(Ledger.plain(edit.premium));
            members.setText(edit.members);
            number.setText(edit.number);
        }
        TextView err = error(b);
        TextView save = u.primary("Save");
        b.addView(save);
        if (edit != null) b.addView(removeLink("Remove this policy", () -> {
            if (edit.pending()) {
                Store.removeOps(a, Collections.singleton(edit.opId));
                a.changed();
            } else {
                a.queue("policy_remove", MainActivity.fields("id", edit.id), "Remove " + edit.name);
            }
        }));
        if (edit == null) focus(name);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            BigDecimal cv = Ledger.parse(cover.getText().toString()), pr = Ledger.parse(premium.getText().toString());
            String e = null;
            if (n.isEmpty()) e = "Give the policy a name.";
            else if (cv == null || cv.signum() <= 0) e = "Enter the cover amount.";
            if (e != null) { err.setText(e); return; }
            JSONObject f = MainActivity.fields("name", n, "type", s.type, "insurer", insurer.getText().toString().trim(),
                    "number", number.getText().toString().trim(), "cover", Ledger.plain(cv),
                    "premium", pr == null ? "" : Ledger.plain(pr), "every", s.every, "renews", s.start,
                    "account", s.account, "members", members.getText().toString().trim());
            a.closeAllPages();
            if (edit != null && edit.pending()) {
                Store.updateOp(a, edit.opId, f, "Policy " + n);
                a.changed();
            } else {
                if (edit != null) MainActivity.put(f, "id", edit.id);
                a.queue("policy_save", f, "Policy " + n);
            }
            a.askNotifications();
        });
    }

    // ================================================================ Plan tab
    // One path: today → the base (emergency fund, insurance, no card debt) → short-term goals as
    // milestones, by date → financial freedom, the big goal at the end.

    private static final int NODE_START = 0, NODE_STEP = 1, NODE_ADD = 2, NODE_DEST = 3, NODE_BASE = 4;

    void goalsTab() {
        Ledger L = L();
        LinearLayout c = content();
        TextView about = u.link("About you");
        about.setOnClickListener(v -> a.pui.aboutForm());
        a.header("Plan", L.loaded ? about : null);
        if (!L.loaded) { a.notLoaded(); return; }
        Plan plan = Plan.of(L);
        Wealth.Status freedom = null;
        List<Wealth.Status> steps = new ArrayList<>();
        for (Wealth.Status s : L.w.goalStatuses()) {
            if ("corpus".equals(s.goal.kind)) freedom = s;
            else steps.add(s);
        }
        String sub = "First the base that keeps you safe, then your goals, on the way to "
                + (freedom == null ? "the big one: financial freedom." : "financial freedom in " + freedom.date.substring(0, 4) + ".");
        TextView st = u.tv(sub, 14, u.muted);
        st.setLineSpacing(0, 1.15f);
        st.setPadding(0, 0, 0, u.dp(4));
        c.addView(st);
        TextView again = u.link(Store.prefs(a).getBoolean("guide_done", false) ? "Go through the guide again" : "Answer a few questions to set up your plan");
        again.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        again.setGravity(Gravity.START);
        again.setPadding(0, u.dp(4), 0, u.dp(16));
        again.setOnClickListener(v -> a.guide.start());
        c.addView(again, new LinearLayout.LayoutParams(-2, -2));

        c.addView(pathRow(NODE_START, null, false, u.dp(11), today(L)));
        for (Plan.Step base : plan.steps) {
            boolean now = base.key.equals(plan.current);
            if ("invest".equals(base.key) && !now) continue;        // the milestones below are this step
            c.addView(baseRow(base, now, a.pui.stepBody(plan, base, now)));
        }
        for (Wealth.Status s : steps) c.addView(pathRow(NODE_STEP, s, true, u.dp(19), milestone(s)));
        c.addView(pathRow(NODE_ADD, null, true, u.dp(19), addMilestone(steps.isEmpty())));
        View dest = destination(freedom);
        c.addView(pathRow(NODE_DEST, freedom, true, u.dp(50), dest));
    }

    /** A step of the path: the rail with its node on the left, what it is on the right. */
    private LinearLayout pathRow(int kind, Wealth.Status s, boolean above, int nodeY, View body) {
        float progress = s == null ? 0 : (float) Math.max(0, Math.min(1, s.progress));
        String state = s == null ? "empty" : "done".equals(s.status) ? "done" : "open";
        return row(rail(kind, progress, state, above, kind != NODE_DEST, nodeY, null), kind == NODE_DEST, body);
    }

    /** A step of the base: done ones are a line, the one to do now stands out. */
    private LinearLayout baseRow(Plan.Step st, boolean now, View body) {
        float progress = st.target.signum() > 0 && !"debt".equals(st.key) && !"invest".equals(st.key)
                ? Math.max(0, Math.min(1, st.have.floatValue() / st.target.floatValue())) : 0;
        String state = now ? "current" : st.status;
        return row(rail(NODE_BASE, progress, state, true, true, u.dp(now ? 31 : 21), Gfx.stepEmoji(st.key)), false, body);
    }

    private LinearLayout row(View rail, boolean dest, View body) {
        LinearLayout row = u.hrow();
        row.setGravity(Gravity.TOP);
        row.addView(rail);
        LinearLayout.LayoutParams lp = Ui.weight(1);
        if (dest) lp.topMargin = u.dp(4);
        row.addView(body, lp);
        return row;
    }

    /** state: done, open, ask, skip, current (the step to do now), empty (no freedom goal yet). */
    private View rail(int kind, float progress, String state, boolean above, boolean below, int nodeY, String emoji) {
        final boolean done = "done".equals(state);
        final boolean empty = "empty".equals(state);
        final android.graphics.drawable.Drawable icon = kind == NODE_DEST
                ? a.getDrawable(R.drawable.ic_goals).mutate() : null;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
        e.setTextAlign(Paint.Align.CENTER);
        View v = new View(a) {
            @Override
            protected void onDraw(Canvas cv) {
                float cx = getWidth() / 2f, cy = nodeY;
                float r = u.dp(kind == NODE_START ? 5 : kind == NODE_DEST ? 20 : kind == NODE_BASE ? 15 : 10);
                float gap = u.dp(5);
                p.setPathEffect(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(u.dp(2));
                p.setColor(u.line);
                if (above) cv.drawLine(cx, 0, cx, cy - r - gap, p);
                if (below) cv.drawLine(cx, cy + r + gap, cx, getHeight(), p);
                android.graphics.RectF box = new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r);
                switch (kind) {
                    case NODE_START:
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(u.accent);
                        cv.drawCircle(cx, cy, r, p);
                        break;
                    case NODE_ADD:
                        p.setColor(u.accent);
                        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{u.dp(3), u.dp(3)}, 0));
                        cv.drawCircle(cx, cy, r, p);
                        p.setPathEffect(null);
                        cv.drawLine(cx - r * 0.45f, cy, cx + r * 0.45f, cy, p);
                        cv.drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.45f, p);
                        break;
                    case NODE_BASE: {                       // a step of the base: its icon in a ring
                        if (done) {
                            p.setStyle(Paint.Style.FILL);
                            p.setColor(u.good);
                            cv.drawCircle(cx, cy, r * 0.8f, p);
                            Gfx.check(cv, p, cx, cy, r * 0.8f, u.onAccent);
                            break;
                        }
                        boolean now = "current".equals(state);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(now ? u.tint : u.surface);
                        cv.drawCircle(cx, cy, r, p);
                        p.setStyle(Paint.Style.STROKE);
                        if ("skip".equals(state)) {
                            p.setStrokeWidth(u.dp(1.5f));
                            p.setColor(u.line);
                            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{u.dp(3), u.dp(3)}, 0));
                            cv.drawCircle(cx, cy, r * 0.85f, p);
                            p.setPathEffect(null);
                        } else {
                            p.setStrokeWidth(u.dp(2.5f));
                            box.inset(u.dp(1.25f), u.dp(1.25f));
                            p.setColor(u.line);
                            cv.drawArc(box, 0, 360, false, p);
                            p.setColor(u.accent);
                            if (now && progress <= 0) cv.drawArc(box, 0, 360, false, p);
                            else if (progress > 0) cv.drawArc(box, -90, Math.max(8, 360 * progress), false, p);
                        }
                        if (emoji != null) {
                            e.setTextSize(u.dp(now ? 15 : 13));
                            e.setAlpha(now ? 255 : "skip".equals(state) ? 80 : 150);
                            Paint.FontMetrics fm = e.getFontMetrics();
                            cv.drawText(emoji, cx, cy - (fm.ascent + fm.descent) / 2, e);
                        }
                        break;
                    }
                    case NODE_STEP:
                        if (done) {
                            p.setStyle(Paint.Style.FILL);
                            p.setColor(u.good);
                            cv.drawCircle(cx, cy, r, p);
                            check(cv, p, cx, cy, r);
                        } else {
                            p.setStrokeWidth(u.dp(3));
                            box.inset(u.dp(1.5f), u.dp(1.5f));
                            cv.drawArc(box, 0, 360, false, p);
                            p.setColor(u.accent);
                            if (progress > 0) cv.drawArc(box, -90, Math.max(8, 360 * progress), false, p);
                        }
                        break;
                    default: {                               // the big goal: a ring of progress round a filled badge
                        p.setStrokeWidth(u.dp(3));
                        box.inset(u.dp(1.5f), u.dp(1.5f));
                        if (empty) p.setPathEffect(new android.graphics.DashPathEffect(new float[]{u.dp(4), u.dp(4)}, 0));
                        cv.drawArc(box, 0, 360, false, p);
                        p.setPathEffect(null);
                        if (progress > 0) {
                            p.setColor(done ? u.good : u.accent);
                            cv.drawArc(box, -90, Math.max(8, 360 * progress), false, p);
                        }
                        float inner = r - u.dp(6);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(empty ? u.line : done ? u.good : u.accent);
                        cv.drawCircle(cx, cy, inner, p);
                        if (icon != null) {
                            int half = (int) (inner * 0.62f);
                            icon.setTint(empty ? u.muted : u.onAccent);
                            icon.setBounds((int) cx - half, (int) cy - half, (int) cx + half, (int) cy + half);
                            icon.draw(cv);
                        }
                    }
                }
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(u.dp(48), -1));
        return v;
    }

    private void check(Canvas cv, Paint p, float cx, float cy, float r) {
        Gfx.check(cv, p, cx, cy, r, u.onAccent);
    }

    private View today(Ledger L) {
        LinearLayout v = u.vcol();
        v.setPadding(u.dp(4), u.dp(1), u.dp(4), u.dp(22));
        LinearLayout top = u.hrow();
        top.addView(Ui.medium(u.tv("Today", 15, u.text)));
        top.addView(u.tv("  ·  net worth " + shortMoney(L.netWorth().doubleValue()), 14, u.muted));
        v.addView(top);
        return v;
    }

    /** A short-term goal: one stop on the way. */
    private View milestone(Wealth.Status s) {
        LinearLayout v = u.vcol();
        v.setPadding(u.dp(4), u.dp(10), u.dp(4), u.dp(20));
        v.setBackground(u.ripple(Color.TRANSPARENT, u.dp(12)));
        v.setOnClickListener(x -> goalForm(s.goal));
        LinearLayout top = u.hrow();
        top.addView(u.tv(monthYear(s.date) + " · " + until(s.date), 13, u.muted), Ui.weight(1));
        top.addView(statusText(s));
        v.addView(top);
        TextView n = Ui.medium(u.tv(s.goal.name, 17, u.text));
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(0, u.dp(3), 0, 0);
        v.addView(n);
        TextView amt = u.tv(shortMoney(s.have) + " of " + shortMoney(s.target), 14, u.text);
        amt.setPadding(0, u.dp(2), 0, 0);
        v.addView(amt);
        v.addView(progress(s));
        v.addView(small(pace(s), u.muted, 8));
        if ("behind".equals(s.status) && !s.eta.isEmpty()) v.addView(small("At this pace: " + monthYear(s.eta + "-01"), u.muted, 2));
        if (s.accounts.isEmpty()) v.addView(small("Link an account to track it", u.accent, 2));
        if (s.goal.pending()) v.addView(small("Not synced yet", u.muted, 2));
        return v;
    }

    private View addMilestone(boolean none) {
        LinearLayout v = u.vcol();
        v.setPadding(u.dp(4), u.dp(8), u.dp(4), u.dp(22));
        v.setBackground(u.ripple(Color.TRANSPARENT, u.dp(12)));
        v.setOnClickListener(x -> goalForm(null));
        v.addView(Ui.medium(u.tv("Add a milestone", 15, u.accent)));
        if (none) {
            TextView t = small("A trip, a scooter, an emergency fund: the short-term goals on your way. "
                    + "Kharcha shows how much to put away each month.", u.muted, 4);
            t.setLineSpacing(0, 1.15f);
            v.addView(t);
        }
        return v;
    }

    /** Financial freedom: the end of the path, and the biggest card on it. */
    private View destination(Wealth.Status s) {
        LinearLayout card = u.card();
        card.setPadding(u.dp(18), u.dp(14), u.dp(18), u.dp(18));
        card.setBackground(u.pressable(u.tint, u.dp(18), 0));
        card.setClickable(true);
        card.setOnClickListener(v -> corpusForm(s == null ? null : s.goal));
        LinearLayout top = u.hrow();
        top.addView(u.tv(s == null ? "The big goal" : "Age " + s.retire + " · " + s.date.substring(0, 4)
                + " · " + until(s.date), 13, u.muted), Ui.weight(1));
        if (s != null) top.addView(statusText(s));
        card.addView(top);
        TextView title = Ui.medium(u.tv("Financial freedom", 22, u.text));
        title.setPadding(0, u.dp(2), 0, 0);
        card.addView(title);
        if (s == null) {
            TextView t = u.tv("When could you stop working? Kharcha works out the amount you need to live off "
                    + "your investments, and how much to invest each month to get there.", 14, u.muted);
            t.setLineSpacing(0, 1.15f);
            t.setPadding(0, u.dp(6), 0, 0);
            card.addView(t);
            TextView go = u.primary("Work it out");
            go.setOnClickListener(v -> corpusForm(null));
            card.addView(go);
            return card;
        }
        TextView amount = u.big(shortMoney(s.target));
        amount.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 34);
        amount.setPadding(0, u.dp(12), 0, 0);
        card.addView(amount);
        card.addView(small(s.customTarget
                ? "Your target · worth " + shortMoney(s.targetToday) + " in today's money"
                : "To live off: covers " + shortMoney(s.expenseAtFreedom) + "/month then, which is "
                + shortMoney(s.monthlyExpense) + " today plus rising prices", u.muted, 4));
        card.addView(progress(s));
        card.addView(small("You have " + shortMoney(s.have) + " invested · " + pctText(s.progress), u.text, 8));
        card.addView(small(pace(s), "behind".equals(s.status) ? u.text : u.muted, 4));
        if (s.goal.pending()) card.addView(small("Not synced yet", u.muted, 4));
        return card;
    }

    /** "in 10 months", "in 25 years". */
    private static String until(String iso) {
        LocalDate d = Wealth.date(iso.length() == 7 ? iso + "-01" : iso);
        long m = java.time.temporal.ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), d.withDayOfMonth(1));
        if (m < 0) return "passed";
        if (m == 0) return "this month";
        if (m < 24) return "in " + m + (m == 1 ? " month" : " months");
        return "in " + Math.round(m / 12.0) + " years";
    }

    private String pace(Wealth.Status s) {
        if ("done".equals(s.status)) return "Reached. Well done.";
        String in = shortMoney(s.monthly) + "/month going in";
        if ("on_track".equals(s.status)) return in;
        return "Needs " + shortMoney(Math.ceil(s.need / 100) * 100) + "/month" + (s.monthly > 0 ? " · " + in : "");
    }

    /** Reached / On track in green; otherwise "Not started" (grey) or "Needs more" (amber), never a wall of red. */
    private TextView statusText(Wealth.Status s) {
        boolean behind = !"done".equals(s.status) && !"on_track".equals(s.status);
        boolean fresh = behind && s.have <= 0 && s.monthly <= 0;
        String t = "done".equals(s.status) ? "✓ Reached" : "on_track".equals(s.status) ? "On track"
                : fresh ? "Not started" : "Needs more";
        TextView v = u.tv(t, 13, !behind ? u.good : fresh ? u.muted : u.warn);
        if (behind) Ui.medium(v);
        return v;
    }

    private View progress(Wealth.Status s) {
        float frac = (float) s.progress;
        LinearLayout track = new LinearLayout(a);
        track.setBackground(u.rounded(u.line, u.dp(3), 0));
        track.setClipToOutline(true);
        View fill = new View(a);
        fill.setBackgroundColor("done".equals(s.status) ? u.good : u.accent);
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, frac));
        track.addView(new View(a), new LinearLayout.LayoutParams(0, -1, 1f - frac));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, u.dp(6));
        lp.topMargin = u.dp(10);
        track.setLayoutParams(lp);
        return track;
    }

    TextView small(String s, int color, int top) {
        TextView t = u.tv(s, 13, color);
        t.setPadding(0, u.dp(top), 0, 0);
        return t;
    }

    void goalForm(Wealth.Goal edit) {
        if (!ready()) return;
        Ledger L = L();
        LinearLayout b = a.openPage(edit != null ? edit.name : "New milestone");
        S s = new S();
        s.start = edit != null && !edit.date.isEmpty() ? edit.date : LocalDate.now().plusYears(1).toString();
        if (edit != null) s.picked.addAll(edit.linked());
        EditText name = labeled(b, "Name", u.field("e.g. Scooter, Trip to Goa"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText target = labeled(b, "Amount, in today's prices", money(L.currency + "0"));
        b.addView(u.label("By"));
        b.addView(monthChip(() -> s.start, v -> s.start = v));
        b.addView(u.label("Money kept in"));
        List<String> names = new ArrayList<>();
        for (Ledger.Account x : L.accounts) if (!"owe".equals(x.cls()) && !x.closed) names.add(x.name);
        TextView preview = u.tv("", 14, u.text);
        EditText infl = u.field("6"), ret = u.field("7");
        Runnable update = () -> {
            Wealth.Goal g = new Wealth.Goal();
            g.name = "x";
            g.target = orZero(Ledger.parse(target.getText().toString()));
            g.date = s.start;
            g.accounts = String.join(";", s.picked);
            g.inflation = infl.getText().toString().trim().isEmpty() ? (edit != null ? edit.inflation : "6") : infl.getText().toString();
            g.ret = ret.getText().toString().trim().isEmpty() ? (edit != null ? edit.ret : "7") : ret.getText().toString();
            if (g.target.signum() <= 0) { preview.setText(""); return; }
            Wealth.Status st = L.w.status(g, new HashSet<>(), new ArrayList<>());
            preview.setText(shortMoney(st.target) + " by then, with rising prices. "
                    + ("done".equals(st.status) ? "You have it already." : "on_track".equals(st.status)
                    ? "You're on track." : "Put away " + shortMoney(Math.ceil(st.need / 100) * 100) + " a month"
                    + (st.monthly > 0 ? " (now " + shortMoney(st.monthly) + ")." : ".")));
        };
        b.addView(multiChips(names, s.picked, update));
        hint(b, "Pick the accounts you're saving this in. Their value counts towards the goal, and SIPs into them count as money going in.");
        b.addView(u.label("Assumptions, % a year"));
        LinearLayout pair = u.hrow();
        infl.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        ret.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        pair.addView(caption("Prices rise", infl), Ui.weight(1));
        View gap = new View(a);
        pair.addView(gap, new LinearLayout.LayoutParams(u.dp(12), 1));
        pair.addView(caption("Savings grow", ret), Ui.weight(1));
        b.addView(pair);
        if (edit != null) {
            name.setText(edit.name);
            target.setText(Ledger.plain(edit.target));
            infl.setText(edit.inflation);
            ret.setText(edit.ret);
        }
        preview.setPadding(0, u.dp(16), 0, 0);
        b.addView(preview);
        for (EditText e : new EditText[]{target, infl, ret}) e.addTextChangedListener(new MainActivity.Watcher(t -> update.run()));
        update.run();
        TextView err = error(b);
        TextView save = u.primary("Save goal");
        b.addView(save);
        if (edit != null) b.addView(removeLink("Remove this goal", () -> removeGoal(edit)));
        if (edit == null) focus(name);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            BigDecimal t = Ledger.parse(target.getText().toString());
            String e = null;
            if (n.isEmpty()) e = "Give the goal a name.";
            else if (t == null || t.signum() <= 0) e = "Enter how much it costs today.";
            else if (s.start.substring(0, 7).compareTo(LocalDate.now().toString().substring(0, 7)) <= 0) e = "Pick a month in the future.";
            if (e != null) { err.setText(e); return; }
            JSONObject f = MainActivity.fields("kind", edit != null ? edit.kind : "goal", "name", n, "target", Ledger.plain(t),
                    "date", s.start.substring(0, 7), "accounts", String.join(";", s.picked),
                    "inflation", infl.getText().toString().trim(), "ret", ret.getText().toString().trim());
            saveGoal(edit, f, "Goal " + n);
        });
    }

    void corpusForm(Wealth.Goal edit) {
        if (!ready()) return;
        Ledger L = L();
        LinearLayout b = a.openPage("Financial freedom");
        hint(b, "The amount that, invested, pays your expenses for life, so work becomes optional.");
        EditText age = labeled(b, "Your age", u.field("e.g. 25"));
        EditText retire = labeled(b, "Free by age", u.field("e.g. 50"));
        EditText target = labeled(b, "Your target amount", money("Optional, e.g. 50000000 for ₹5 Cr"));
        hint(b, "The total you want saved by then. Leave it empty and Kharcha works it out from your expenses.");
        EditText expense = labeled(b, "Monthly expenses today", money(""));
        BigDecimal avg = L.w.avgMonthlyExpense();
        expense.setHint(avg.signum() > 0 ? L.fmt(avg) + " (your average)" : L.currency + "0");
        for (EditText e : new EditText[]{age, retire}) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        b.addView(u.label("Assumptions, % a year"));
        EditText infl = u.field("6"), before = u.field("11"), after = u.field("7"), life = u.field("85");
        for (EditText e : new EditText[]{infl, before, after}) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        life.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout r1 = u.hrow(), r2 = u.hrow();
        r1.addView(caption("Returns till then", before), Ui.weight(1));
        r1.addView(new View(a), new LinearLayout.LayoutParams(u.dp(12), 1));
        r1.addView(caption("Returns after", after), Ui.weight(1));
        r2.addView(caption("Prices rise", infl), Ui.weight(1));
        r2.addView(new View(a), new LinearLayout.LayoutParams(u.dp(12), 1));
        r2.addView(caption("Plan until age", life), Ui.weight(1));
        b.addView(r1);
        b.addView(r2);
        if (edit != null) {
            age.setText(edit.params.getOrDefault("age", ""));
            retire.setText(edit.params.getOrDefault("retire", ""));
            expense.setText(edit.params.getOrDefault("expense", ""));
            target.setText(edit.params.getOrDefault("target", ""));
            life.setText(edit.params.getOrDefault("life", ""));
            after.setText(edit.params.getOrDefault("post", ""));
            infl.setText(edit.inflation);
            before.setText(edit.ret);
        }
        LinearLayout card = u.card();
        card.setBackground(u.rounded(u.tint, u.dp(16), 0));
        TextView big = Ui.medium(u.tv("", 20, u.text));
        TextView line = u.tv("", 14, u.text);
        line.setLineSpacing(0, 1.15f);
        line.setPadding(0, u.dp(6), 0, 0);
        card.addView(big);
        card.addView(line);
        b.addView(card);
        Runnable update = () -> {
            int ag = Wealth.toInt(age.getText().toString(), -1), rt = Wealth.toInt(retire.getText().toString(), -1);
            if (ag <= 0 || rt <= ag) {
                big.setText("—");
                line.setText("Enter your age and the age you'd like to be free by.");
                return;
            }
            Wealth.Goal g = new Wealth.Goal();
            g.kind = "corpus";
            g.params.put("age", String.valueOf(ag));
            g.params.put("retire", String.valueOf(rt));
            put(g, "life", life, "85");
            put(g, "post", after, "7");
            if (Ledger.parse(expense.getText().toString()) != null) g.params.put("expense", Ledger.plain(Ledger.parse(expense.getText().toString())));
            BigDecimal own = Ledger.parse(target.getText().toString());
            if (own != null && own.signum() > 0) g.params.put("target", Ledger.plain(own));
            g.inflation = infl.getText().toString().trim().isEmpty() ? "6" : infl.getText().toString().trim();
            g.ret = before.getText().toString().trim().isEmpty() ? "11" : before.getText().toString().trim();
            Set<String> taken = new HashSet<>();
            for (Wealth.Goal o : L.w.goals) if (!"corpus".equals(o.kind)) taken.addAll(o.linked());
            List<String> invest = new ArrayList<>();
            for (Ledger.Account x : L.accounts) if (Wealth.INVEST.contains(x.cls())) invest.add(x.name);
            Wealth.Status st = L.w.status(g, taken, invest);
            big.setText(shortMoney(st.target) + " by " + st.date.substring(0, 4));
            line.setText((st.customTarget ? "Worth " + shortMoney(st.targetToday) + " in today's money. " : "")
                    + ("done".equals(st.status) ? "You're there already."
                    : "Invest " + shortMoney(Math.ceil(st.need / 100) * 100) + " a month from now"
                    + (st.monthly > 0 ? " (you put in " + shortMoney(st.monthly) + " now)" : "") + ". You have "
                    + shortMoney(st.have) + " invested today."));
        };
        for (EditText e : new EditText[]{age, retire, target, expense, infl, before, after, life})
            e.addTextChangedListener(new MainActivity.Watcher(t -> update.run()));
        update.run();
        hint(b, "Counts your investments and FDs, except those linked to another goal. Bank balances don't count.");
        TextView err = error(b);
        TextView save = u.primary("Save");
        b.addView(save);
        if (edit != null) b.addView(removeLink("Remove", () -> removeGoal(edit)));
        if (edit == null) focus(age);
        save.setOnClickListener(v -> {
            int ag = Wealth.toInt(age.getText().toString(), -1), rt = Wealth.toInt(retire.getText().toString(), -1);
            if (ag <= 0 || ag > 100) { err.setText("Enter your age."); return; }
            if (rt <= ag) { err.setText("The freedom age must be more than your age."); return; }
            BigDecimal ex = Ledger.parse(expense.getText().toString());
            BigDecimal own = Ledger.parse(target.getText().toString());
            if (!target.getText().toString().trim().isEmpty() && (own == null || own.signum() <= 0)) {
                err.setText("The target isn't a number.");
                return;
            }
            JSONObject f = MainActivity.fields("kind", "corpus", "name", "Financial freedom", "age", String.valueOf(ag),
                    "target", own == null ? "" : Ledger.plain(own), "replace", true,
                    "retire", String.valueOf(rt), "expense", ex == null ? "" : Ledger.plain(ex),
                    "life", life.getText().toString().trim(), "post", after.getText().toString().trim(),
                    "inflation", infl.getText().toString().trim(), "ret", before.getText().toString().trim());
            saveGoal(edit, f, "Financial freedom at " + rt);
        });
    }

    private static void put(Wealth.Goal g, String k, EditText e, String def) {
        String v = e.getText().toString().trim();
        g.params.put(k, v.isEmpty() ? def : v);
    }

    private void saveGoal(Wealth.Goal edit, JSONObject f, String label) {
        a.closeAllPages();
        if (edit != null && edit.pending()) {
            Store.updateOp(a, edit.opId, f, label);
            a.changed();
        } else {
            if (edit != null) MainActivity.put(f, "id", edit.id);
            a.queue("goal_save", f, label);
        }
    }

    private void removeGoal(Wealth.Goal g) {
        if (g.pending()) {
            Store.removeOps(a, Collections.singleton(g.opId));
            a.changed();
        } else {
            a.queue("goal_remove", MainActivity.fields("id", g.id), "Remove goal " + g.name);
        }
    }

    // ================================================================ building blocks

    private LinearLayout row(View.OnClickListener click) {
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(10), 0, u.dp(10));
        r.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
        r.setClickable(true);
        r.setOnClickListener(click);
        return r;
    }

    private View twoLines(String top, String sub) {
        LinearLayout l = u.vcol();
        TextView t = u.tv(top, 15, u.text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(t);
        if (!sub.isEmpty()) {
            TextView s = u.tv(sub, 13, u.muted);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            l.addView(s);
        }
        return l;
    }

    EditText labeled(LinearLayout b, String label, EditText e) {
        b.addView(u.label(label));
        ((LinearLayout.LayoutParams) e.getLayoutParams()).topMargin = 0;
        b.addView(e);
        return e;
    }

    private View caption(String label, EditText e) {
        LinearLayout l = u.vcol();
        TextView t = u.tv(label, 13, u.muted);
        t.setPadding(0, u.dp(4), 0, u.dp(2));
        l.addView(t);
        ((LinearLayout.LayoutParams) e.getLayoutParams()).topMargin = 0;
        l.addView(e);
        return l;
    }

    EditText money(String hint) {
        EditText e = u.field(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }

    void hint(LinearLayout b, String s) {
        TextView t = u.tv(s, 13, u.muted);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, u.dp(8), 0, 0);
        b.addView(t);
    }

    TextView error(LinearLayout b) {
        TextView t = u.tv("", 14, u.danger);
        t.setPadding(0, u.dp(12), 0, 0);
        b.addView(t);
        return t;
    }

    private View removeLink(String label, Runnable onConfirm) {
        TextView t = u.link(label);
        t.setTextColor(u.danger);
        t.setOnClickListener(v -> new AlertDialog.Builder(a).setMessage(label + "?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> { a.closeAllPages(); onConfirm.run(); })
                .show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = u.dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    void focus(EditText e) {
        e.requestFocus();
        a.h.postDelayed(() -> a.getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(e, 0), 150);
    }

    /** Chips for label/value pairs. */
    HorizontalScrollView pairs(String[][] opts, Supplier<String> get, Consumer<String> set) {
        List<String> labels = new ArrayList<>();
        for (String[] o : opts) labels.add(o[0]);
        return a.chipRow(labels, () -> labelOf(opts, get.get()), v -> set.accept(valueOf(opts, v)));
    }

    private HorizontalScrollView multiChips(List<String> opts, Set<String> picked, Runnable changed) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout l = u.hrow();
        l.setPadding(0, u.dp(8), 0, u.dp(2));
        for (String o : opts) {
            TextView c = u.chip(o);
            u.styleChip(c, picked.contains(o));
            c.setOnClickListener(v -> {
                if (!picked.remove(o)) picked.add(o);
                u.styleChip(c, picked.contains(o));
                changed.run();
            });
            l.addView(c);
        }
        hs.addView(l);
        return hs;
    }

    /** Today / a picked date. pastOnly limits the picker to today and before. */
    private HorizontalScrollView dateChips(Supplier<String> get, Consumer<String> set, boolean pastOnly) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout l = u.hrow();
        l.setPadding(0, u.dp(8), 0, u.dp(2));
        TextView today = u.chip("Today"), pick = u.chip("");
        Runnable show = () -> {
            String d = get.get();
            boolean isToday = LocalDate.now().toString().equals(d);
            pick.setText(d.isEmpty() || isToday ? "Pick a date" : longDate(d));
            u.styleChip(today, isToday);
            u.styleChip(pick, !d.isEmpty() && !isToday);
        };
        today.setOnClickListener(v -> { set.accept(LocalDate.now().toString()); show.run(); });
        pick.setOnClickListener(v -> {
            LocalDate d = get.get().isEmpty() ? LocalDate.now() : Wealth.date(get.get());
            DatePickerDialog dp = new DatePickerDialog(a, (view, y, m, day) -> {
                set.accept(LocalDate.of(y, m + 1, day).toString());
                show.run();
            }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
            if (pastOnly) dp.getDatePicker().setMaxDate(System.currentTimeMillis());
            dp.show();
        });
        l.addView(today);
        l.addView(pick);
        hs.addView(l);
        show.run();
        return hs;
    }

    /** 1, 2, 3 or 5 years from the start, or a picked date. */
    private HorizontalScrollView termChips(Supplier<String> start, Supplier<String> get, Consumer<String> set) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout l = u.hrow();
        l.setPadding(0, u.dp(8), 0, u.dp(2));
        int[] years = {1, 2, 3, 5};
        TextView[] chips = new TextView[years.length];
        TextView pick = u.chip("");
        Runnable show = () -> {
            boolean preset = false;
            for (int i = 0; i < years.length; i++) {
                boolean on = Wealth.date(start.get()).plusYears(years[i]).toString().equals(get.get());
                u.styleChip(chips[i], on);
                preset |= on;
            }
            pick.setText(preset || get.get().isEmpty() ? "Pick a date" : longDate(get.get()));
            u.styleChip(pick, !preset && !get.get().isEmpty());
        };
        for (int i = 0; i < years.length; i++) {
            final int y = years[i];
            chips[i] = u.chip(y == 1 ? "1 year" : y + " years");
            chips[i].setOnClickListener(v -> { set.accept(Wealth.date(start.get()).plusYears(y).toString()); show.run(); });
            l.addView(chips[i]);
        }
        pick.setOnClickListener(v -> {
            LocalDate d = get.get().isEmpty() ? LocalDate.now().plusYears(1) : Wealth.date(get.get());
            new DatePickerDialog(a, (view, y, m, day) -> {
                set.accept(LocalDate.of(y, m + 1, day).toString());
                show.run();
            }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
        });
        l.addView(pick);
        hs.addView(l);
        show.run();
        hs.setTag(show);
        return hs;
    }

    private HorizontalScrollView endChips(Supplier<String> get, Consumer<String> set) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout l = u.hrow();
        l.setPadding(0, u.dp(8), 0, u.dp(2));
        TextView never = u.chip("Never"), pick = u.chip("");
        Runnable show = () -> {
            String d = get.get();
            pick.setText(d.isEmpty() ? "Pick a date" : longDate(d));
            u.styleChip(never, d.isEmpty());
            u.styleChip(pick, !d.isEmpty());
        };
        never.setOnClickListener(v -> { set.accept(""); show.run(); });
        pick.setOnClickListener(v -> {
            LocalDate d = get.get().isEmpty() ? LocalDate.now().plusYears(1) : Wealth.date(get.get());
            new DatePickerDialog(a, (view, y, m, day) -> {
                set.accept(LocalDate.of(y, m + 1, day).toString());
                show.run();
            }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
        });
        l.addView(never);
        l.addView(pick);
        hs.addView(l);
        show.run();
        return hs;
    }

    private View monthChip(Supplier<String> get, Consumer<String> set) {
        TextView c = u.chip("");
        Runnable show = () -> {
            c.setText(monthYear(get.get()));
            u.styleChip(c, true);
        };
        c.setOnClickListener(v -> {
            LocalDate d = Wealth.date(get.get());
            DatePickerDialog dp = new DatePickerDialog(a, (view, y, m, day) -> {
                set.accept(LocalDate.of(y, m + 1, 1).toString());
                show.run();
            }, d.getYear(), d.getMonthValue() - 1, 1);
            dp.getDatePicker().setMinDate(System.currentTimeMillis());
            dp.setTitle("Pick any day in the month");
            dp.show();
        });
        show.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = u.dp(8);
        c.setLayoutParams(lp);
        return c;
    }

    private void amountDialog(String title, BigDecimal start, Consumer<BigDecimal> done) {
        LinearLayout box = u.vcol();
        box.setPadding(u.dp(22), u.dp(8), u.dp(22), 0);
        EditText e = money(L().currency + "0");
        if (start != null) e.setText(Ledger.plain(start.setScale(0, RoundingMode.HALF_UP)));
        e.setSelectAllOnFocus(true);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dlg, w) -> {
                    BigDecimal v = Ledger.parse(e.getText().toString());
                    if (v != null && v.signum() >= 0) done.accept(v);
                }).show();
        e.requestFocus();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void toast(String s) {
        Toast.makeText(a, s, Toast.LENGTH_LONG).show();
    }

    // ================================================================ words and numbers

    static String labelOf(String[][] opts, String value) {
        for (String[] o : opts) if (o[1].equalsIgnoreCase(value)) return o[0];
        return value;
    }

    static String valueOf(String[][] opts, String label) {
        for (String[] o : opts) if (o[0].equalsIgnoreCase(label)) return o[1];
        return label;
    }

    static String typeLabel(String type) {
        for (String[][] list : new String[][][]{MONEY_TYPES, INVEST_TYPES}) {
            for (String[] o : list) if (o[1].equalsIgnoreCase(type)) return o[0];
        }
        if ("fd".equalsIgnoreCase(type)) return "Fixed deposit";
        if ("rd".equalsIgnoreCase(type)) return "Recurring deposit";
        return MainActivity.cap(type);
    }

    static String everyLabel(String every) {
        return labelOf(EVERY, every);
    }

    /** ₹840, ₹5.6K, ₹2.49L, ₹4.43Cr. */
    String shortMoney(double v) {
        return L().cmp(v);
    }

    private static String trim(double x) {
        String s = String.format(Locale.ROOT, "%.2f", x);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String pctText(double frac) {
        double p = frac * 100;
        return p > 0 && p < 1 ? "<1%" : Math.round(p) + "%";
    }

    static String shortDate(String iso) {
        LocalDate d = Wealth.date(iso);
        return d.format(DateTimeFormatter.ofPattern(d.getYear() == LocalDate.now().getYear() ? "d MMM" : "d MMM yyyy"));
    }

    static String longDate(String iso) {
        return Wealth.date(iso).format(DateTimeFormatter.ofPattern("d MMM yyyy"));
    }

    static String monthYear(String iso) {
        return Wealth.date(iso.length() == 7 ? iso + "-01" : iso).format(DateTimeFormatter.ofPattern("MMM yyyy"));
    }

    static String monthName(String ym) {
        return Wealth.date(ym + "-01").getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault());
    }

    private static BigDecimal orZero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
