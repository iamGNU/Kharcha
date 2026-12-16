package app.fin.sms;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The money coach on screen: the "Pay yourself first" card on Home, the base steps on the Plan
 * tab, a page per step (what to do, why, good to know) and the About you form. The rules are in Plan.
 */
final class PlanUi {
    private static final String[] ORDER = {"starter", "health", "term", "debt", "full", "invest"};
    private static final String[][] SAVE = {{"10%", "10%"}, {"20%", "20%"}, {"30%", "30%"}, {"Fixed amount", "fixed"}};
    private static final String[][] FAMILY = {{"Just me", "1"}, {"2", "2"}, {"3", "3"}, {"4", "4"}, {"5", "5"}, {"6", "6"}};
    private static final String[][] YES_NO = {{"Yes", "yes"}, {"No", "no"}};
    private static final String[][] MONTHS = {{"3 months", "3"}, {"6 months", "6"}, {"9 months", "9"}, {"12 months", "12"}};

    private final MainActivity a;
    private final Ui u;
    private final WealthUi w;

    PlanUi(MainActivity a, WealthUi w) {
        this.a = a;
        this.u = a.u;
        this.w = w;
    }

    private Ledger L() { return a.L; }

    // ================================================================ Home: pay yourself first

    /** Home: how much to set aside before spending, then the next step on the path. */
    void homeCards(Plan p) {
        if (p.target.signum() > 0) payFirst(p);
        else {
            LinearLayout card = u.card();
            LinearLayout top = u.hrow();
            top.addView(a.g.avatar("🐷", null, 40));
            TextView t = u.tv("Add your income, and Kharcha tells you how much to set aside before you spend.", 14, u.text);
            t.setLineSpacing(0, 1.15f);
            top.addView(t, Ui.weight(1));
            card.addView(top);
            card.addView(inlineLink("About you", this::aboutForm));
            a.content.addView(card);
        }
        nextStep(p);
    }

    /** Pay yourself first: a ring that fills as you set money aside, and where each part goes. */
    private void payFirst(Plan p) {
        Ledger L = L();
        String month = WealthUi.monthName(p.month);
        boolean done = p.left.signum() <= 0;
        LinearLayout card = u.card();
        LinearLayout top = u.hrow();
        List<Gfx.Seg> got = new ArrayList<>();
        got.add(new Gfx.Seg("Set aside", p.setAside.min(p.target).doubleValue(), done ? u.good : u.aqua, false));
        TextView pig = u.tv("🐷", 18, u.text);
        pig.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 20);
        View ring = a.g.ring(got, p.target.doubleValue(), 52, 5, pig);
        ((LinearLayout.LayoutParams) ring.getLayoutParams()).rightMargin = u.dp(14);
        top.addView(ring);
        LinearLayout txt = u.vcol();
        txt.addView(Ui.medium(u.tv("Pay yourself first", 16, u.text)));
        String sub = done ? "✓ Done for " + month
                : p.expected ? "When income comes in, set aside " + L.cmp(p.target) + " first"
                : L.cmp(p.setAside) + " of " + L.cmp(p.target) + " set aside";
        TextView st = u.tv(sub, 13, done ? u.good : u.muted);
        st.setPadding(0, u.dp(2), 0, 0);
        txt.addView(st);
        top.addView(txt, Ui.weight(1));
        if (p.streak > 0) {
            TextView streak = Ui.medium(u.tv("🔥 " + p.streak, 14, u.text));
            streak.setPadding(u.dp(10), u.dp(5), u.dp(10), u.dp(5));
            streak.setBackground(u.rounded(u.soft, u.dp(14), 0));
            streak.setContentDescription(p.streak + (p.streak == 1 ? " month" : " months") + " in a row");
            top.addView(streak);
        }
        card.addView(top);
        if (!done) {
            for (Plan.Part x : p.split) card.addView(partRow(p, x));
        } else if (p.streak > 1) {
            card.addView(w.small(p.streak + " months in a row. Keep it going.", u.muted, 10));
        }
        if (p.tracked < 28 && !"you".equals(p.costsFrom)) {
            TextView est = w.small(("income".equals(p.costsFrom) ? "Until you've tracked a month, Kharcha assumes you spend what you earn."
                    : "Costs are estimated from " + p.tracked + (p.tracked == 1 ? " day" : " days") + " of entries.")
                    + " Tell Kharcha what a month costs you.", u.muted, 12);
            est.setLineSpacing(0, 1.15f);
            est.setOnClickListener(v -> aboutForm());
            card.addView(est);
        }
        a.content.addView(card);
    }

    /** The next step: the six steps as a path of icons, and what to do now. */
    private void nextStep(Plan p) {
        Ledger L = L();
        Plan.Step cur = p.step(p.current);
        if (cur == null) return;
        LinearLayout card = u.card();
        card.setBackground(u.pressable(u.tint, u.dp(16), 0));
        card.setClickable(true);
        card.setOnClickListener(v -> stepPage(cur.key));
        card.addView(u.tv("Your path · step " + (index(cur.key) + 1) + " of " + ORDER.length, 13, u.accent));
        String[] states = new String[ORDER.length];
        for (int i = 0; i < ORDER.length; i++) {
            Plan.Step s = p.step(ORDER[i]);
            states[i] = s == null ? "open" : s.status;
        }
        View path = a.g.ladder(ORDER, states, index(cur.key), i -> stepPage(ORDER[i]));
        ((LinearLayout.LayoutParams) path.getLayoutParams()).topMargin = u.dp(12);
        card.addView(path);
        TextView title = Ui.medium(u.tv(Plan.TITLE.get(cur.key), 17, u.text));
        title.setPadding(0, u.dp(12), 0, 0);
        card.addView(title);
        TextView act = u.tv(p.action(cur, L), 14, u.text);
        act.setLineSpacing(0, 1.15f);
        act.setPadding(0, u.dp(2), 0, 0);
        card.addView(act);
        card.setContentDescription("Next step: " + Plan.TITLE.get(cur.key) + ". " + p.action(cur, L));
        a.content.addView(card);
    }

    private View partRow(Plan p, Plan.Part x) {
        Ledger L = L();
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(14), 0, 0);
        r.addView(a.g.avatar(Gfx.stepEmoji("auto".equals(x.key) ? "invest" : x.key), x.name, 36));
        LinearLayout text = u.vcol();
        TextView name = u.tv(x.name, 15, u.text);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(name);
        String sub = x.auto ? "Automatic · " + x.to : !x.to.isEmpty() ? "→ " + x.to
                : isEf(x.key) ? "Pick the account it lives in" : "Into an investment";
        TextView subT = u.tv(sub, 13, u.muted);
        subT.setSingleLine(true);
        subT.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(subT);
        r.addView(text, Ui.weight(1));
        TextView amt = u.tv(L.cmp(x.amount), 15, u.text);
        amt.setPadding(u.dp(8), 0, u.dp(8), 0);
        r.addView(amt);
        if (!x.auto) {
            TextView go = Ui.medium(u.tv(x.to.isEmpty() && isEf(x.key) ? "Pick" : x.to.isEmpty() ? "How" : "Move", 13, u.onAccent));
            go.setGravity(Gravity.CENTER);
            go.setMinWidth(u.dp(64));
            go.setPadding(u.dp(12), u.dp(7), u.dp(12), u.dp(7));
            go.setBackground(u.ripple(u.accent, u.dp(16)));
            go.setOnClickListener(v -> {
                if (!x.to.isEmpty()) move(x.to, x.amount, x.name);
                else if (isEf(x.key)) chooseEmergency();
                else stepPage("invest");
            });
            r.addView(go);
        }
        return r;
    }

    private static boolean isEf(String key) { return "starter".equals(key) || "full".equals(key); }

    // ================================================================ Plan tab: the base steps

    /** Body of a base step on the path: the one to do now is a card, the rest a line or two. */
    View stepBody(Plan p, Plan.Step st, boolean now) {
        Ledger L = L();
        if (now) {
            LinearLayout card = u.vcol();
            card.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(16));
            card.setBackground(u.pressable(u.tint, u.dp(16), 0));
            card.setClickable(true);
            card.setOnClickListener(v -> stepPage(st.key));
            card.addView(u.tv("Do this now · step " + (index(st.key) + 1) + " of " + ORDER.length, 13, u.accent));
            TextView t = Ui.medium(u.tv(Plan.TITLE.get(st.key), 18, u.text));
            t.setPadding(0, u.dp(2), 0, 0);
            card.addView(t);
            TextView act = u.tv(p.action(st, L), 15, u.text);
            act.setPadding(0, u.dp(4), 0, 0);
            act.setLineSpacing(0, 1.15f);
            card.addView(act);
            if (moneyStep(st)) {
                card.addView(bar(st.have.floatValue() / st.target.floatValue(), false));
                card.addView(w.small(L.cmp(st.have) + " of " + L.cmp(st.target), u.muted, 6));
            }
            for (View b : actions(p, st, true)) card.addView(b);
            card.addView(inlineLink("Why this comes now", () -> stepPage(st.key)));
            LinearLayout wrap = u.vcol();
            wrap.setPadding(0, u.dp(10), 0, u.dp(20));
            wrap.addView(card);
            return wrap;
        }
        LinearLayout v = u.vcol();
        v.setPadding(u.dp(4), u.dp(9), u.dp(4), u.dp(16));
        v.setBackground(u.ripple(Color.TRANSPARENT, u.dp(12)));
        v.setOnClickListener(x -> stepPage(st.key));
        boolean quiet = "done".equals(st.status) || "skip".equals(st.status);
        v.addView(Ui.medium(u.tv(Plan.TITLE.get(st.key), 15, quiet ? u.muted : u.text)));
        TextView act = w.small(p.action(st, L), u.muted, 2);
        act.setLineSpacing(0, 1.1f);
        v.addView(act);
        return v;
    }

    private static boolean moneyStep(Plan.Step st) {
        return st.target.signum() > 0 && ("starter".equals(st.key) || "full".equals(st.key)
                || "health".equals(st.key) || ("term".equals(st.key) && !"ask".equals(st.status)));
    }

    private static int index(String key) { return Arrays.asList(ORDER).indexOf(key); }

    /** The buttons that do the step: move money, add a policy, answer a question. */
    private List<View> actions(Plan p, Plan.Step st, boolean onCard) {
        Ledger L = L();
        List<View> out = new ArrayList<>();
        if ("done".equals(st.status) || "skip".equals(st.status)) return out;
        switch (st.key) {
            case "starter":
            case "full":
                if ("ask".equals(st.status)) out.add(button("Tell Kharcha your costs", this::aboutForm, onCard));
                else if (p.emergency.isEmpty()) out.add(button("Choose where it's kept", this::chooseEmergency, onCard));
                else {
                    String ef = p.emergency.get(0);
                    Plan.Part part = null;
                    for (Plan.Part x : p.split) if (x.key.equals(st.key)) part = x;
                    if (part != null || p.target.signum() <= 0) {          // this month's share, or all of it
                        final BigDecimal m = part != null ? part.amount : st.gap;
                        out.add(button("Move " + L.fmt(m) + " to " + ef, () -> move(ef, m, Plan.TITLE.get(st.key)), onCard));
                    } else {                                            // this month's share is done: show the pace
                        long n = st.gap.divide(p.target, 0, java.math.RoundingMode.CEILING).longValue();
                        TextView pace = w.small((p.left.signum() <= 0 ? "This month's share is set aside. " : "")
                                + "At " + L.cmp(p.target) + " a month, about " + n + (n == 1 ? " month" : " months") + " to go.", u.text, 12);
                        pace.setLineSpacing(0, 1.15f);
                        out.add(pace);
                        out.add(inlineLink("Move extra", () -> move(ef, null, Plan.TITLE.get(st.key))));
                    }
                }
                break;
            case "health":
                out.add(button("Add a policy you have", () -> w.policyForm(null, "health"), onCard));
                break;
            case "term":
                if ("ask".equals(st.status) && !"yes".equals(p.dependents)) {
                    LinearLayout two = u.hrow();
                    TextView yes = u.secondary("Someone does"), no = u.secondary("No one yet");
                    yes.setOnClickListener(v -> savePlan("dependents", "yes"));
                    no.setOnClickListener(v -> savePlan("dependents", "no"));
                    LinearLayout.LayoutParams l1 = Ui.weight(1), l2 = Ui.weight(1);
                    l1.rightMargin = u.dp(8);
                    two.addView(yes, l1);
                    two.addView(no, l2);
                    two.setPadding(0, u.dp(4), 0, 0);
                    out.add(two);
                } else if ("ask".equals(st.status)) {
                    out.add(button("Add your income", this::aboutForm, onCard));
                } else {
                    out.add(button("Add a policy you have", () -> w.policyForm(null, "term"), onCard));
                }
                break;
            case "debt":
                for (Plan.Debt c : p.cards) {
                    if (c.carried.signum() > 0) {
                        out.add(button("Pay " + L.fmt(c.carried) + " to " + c.name, () -> move(c.name, c.carried, "Card bill"), onCard));
                    }
                }
                break;
            default:
                if (p.corpus == null) out.add(button("Work out financial freedom", () -> w.corpusForm(null), onCard));
                else out.add(button("Add a milestone", () -> w.goalForm(null), onCard));
        }
        return out;
    }

    private TextView button(String label, Runnable r, boolean onCard) {
        TextView b = u.primary(label);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).topMargin = u.dp(onCard ? 12 : 16);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    // ================================================================ a page per step

    void stepPage(String key) {
        Ledger L = L();
        Plan p = Plan.of(L);
        Plan.Step st = p.step(key);
        if (st == null) return;
        LinearLayout b = a.openPage(Plan.TITLE.get(key));
        int n = index(key);
        b.addView(a.spaced(u.tv("Step " + (n + 1) + " of " + ORDER.length + " · " + Plan.SHORT.get(key), 14, u.muted), 4));
        boolean now = key.equals(p.current);
        String state; int color;
        switch (st.status) {
            case "done": state = "Done"; color = u.good; break;
            case "skip": state = "Not needed now"; color = u.muted; break;
            default:
                if (now) { state = "Do this now"; color = u.accent; }
                else {
                    Plan.Step before = p.step(p.current);
                    state = before != null && index(p.current) < n ? "After " + Plan.TITLE.get(p.current).toLowerCase() : "To do";
                    color = u.muted;
                }
        }
        LinearLayout head = u.hrow();
        head.setPadding(0, u.dp(16), 0, 0);
        boolean done = "done".equals(st.status);
        TextView icon = u.tv(Gfx.stepEmoji(key), 28, u.text);
        icon.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 30);
        List<Gfx.Seg> got = new ArrayList<>();
        double whole = 1;
        if (moneyStep(st)) {
            got.add(new Gfx.Seg("", st.have.min(st.target).doubleValue(), done ? u.good : u.accent, false));
            whole = st.target.doubleValue();
        } else if (done) {
            got.add(new Gfx.Seg("", 1, u.good, false));
        }
        View ring = a.g.ring(got, whole, 84, 7, icon);
        ((LinearLayout.LayoutParams) ring.getLayoutParams()).rightMargin = u.dp(16);
        head.addView(ring);
        LinearLayout hv = u.vcol();
        hv.addView(Ui.medium(u.tv(state, 15, color)));
        if (moneyStep(st) && !done) {
            long pct = Math.round(st.have.doubleValue() / st.target.doubleValue() * 100);
            hv.addView(w.small(Math.min(99, pct) + "% there · " + L.cmp(st.have) + " of " + L.cmp(st.target), u.muted, 4));
        }
        head.addView(hv, Ui.weight(1));
        b.addView(head);
        TextView act = u.tv(p.action(st, L), 18, u.text);
        act.setLineSpacing(0, 1.15f);
        act.setPadding(0, u.dp(4), 0, 0);
        b.addView(act);

        switch (key) {
            case "starter":
            case "full":
                if (moneyStep(st)) {
                    b.addView(w.small(("starter".equals(key) ? "1 month" : p.months + " months") + " of costs at "
                            + L.cmp(p.costs) + " a month", u.muted, 8));
                }
                LinearLayout kept = u.hrow();
                kept.setPadding(0, u.dp(12), 0, 0);
                kept.addView(u.tv(p.emergency.isEmpty() ? "No account chosen for it yet" : "Kept in " + String.join(", ", p.emergency),
                        14, u.text), Ui.weight(1));
                TextView change = smallLink(p.emergency.isEmpty() ? "Choose" : "Change");
                change.setOnClickListener(v -> chooseEmergency());
                kept.addView(change);
                b.addView(kept);
                break;
            case "health":
                b.addView(w.small("Your own cover: " + L.cmp(st.have) + " of " + L.cmp(st.target)
                        + (p.family <= 1 ? " for one person" : " for " + p.family + " people (a base policy plus a super top-up)"), u.muted, 10));
                BigDecimal work = Ledger.parse(p.workHealth);
                if (work != null && work.signum() > 0) {
                    b.addView(w.small("Plus " + L.cmp(work) + " from work, which ends if you leave the job.", u.muted, 4));
                }
                break;
            case "term":
                if (!"skip".equals(st.status) && st.target.signum() > 0) {
                    b.addView(w.small("Cover: " + L.cmp(st.have) + " of about " + L.cmp(st.target)
                            + " (10× a year's take-home of " + L.cmp(p.income.multiply(BigDecimal.valueOf(12))) + ", plus loans)", u.muted, 10));
                }
                if (!"ask".equals(st.status)) {
                    b.addView(inlineLink("Change: " + ("yes".equals(p.dependents) ? "someone depends on my income" : "no one depends on my income"),
                            () -> savePlan("dependents", "yes".equals(p.dependents) ? "no" : "yes")));
                }
                break;
            case "debt":
                for (Plan.Debt c : p.cards) {
                    b.addView(w.small(c.name + ": " + L.cmp(c.owed) + " on the card"
                            + (c.carried.signum() > 0 ? ", " + L.cmp(c.carried) + " of it carried from before" : ""), u.text, 10));
                }
                for (Plan.Debt x : p.loans) {
                    TextView t = w.small(x.name + ": " + L.cmp(x.owed) + " owed. If its rate is above about 10% (personal and car loans "
                            + "usually are), prepay it before you invest more than your SIPs.", u.muted, 10);
                    t.setLineSpacing(0, 1.15f);
                    b.addView(t);
                }
                break;
            default:
                for (Wealth.Status s : p.goals) {
                    BigDecimal extra = Plan.q(s.need).subtract(Plan.q(s.monthly)).max(BigDecimal.ZERO);
                    b.addView(w.small(s.goal.name + ": " + ("done".equals(s.status) ? "reached"
                            : extra.signum() > 0 ? L.cmp(extra) + " a month more needed" : "on track"), u.text, 10));
                }
                if (p.corpus != null) {
                    BigDecimal extra = Plan.q(p.corpus.need).subtract(Plan.q(p.corpus.monthly)).max(BigDecimal.ZERO);
                    b.addView(w.small("Financial freedom: " + (extra.signum() > 0 ? L.cmp(extra) + " a month more needed" : "on track"), u.text, 10));
                }
        }
        for (View v : actions(p, st, false)) b.addView(v);

        b.addView(u.label("Why"));
        TextView why = u.tv(Plan.WHY.get(key), 15, u.text);
        why.setLineSpacing(0, 1.2f);
        b.addView(why);
        b.addView(u.label("Good to know"));
        for (String tip : Plan.TIPS.get(key)) {
            LinearLayout r = u.hrow();
            r.setGravity(Gravity.TOP);
            r.setPadding(0, u.dp(4), 0, u.dp(4));
            r.addView(u.tv("•  ", 15, u.muted));
            TextView t = u.tv(tip, 15, u.text);
            t.setLineSpacing(0, 1.2f);
            r.addView(t, Ui.weight(1));
            b.addView(r);
        }
        TextView note = w.small(Plan.NOTE, u.muted, 24);
        note.setLineSpacing(0, 1.15f);
        b.addView(note);
    }

    // ================================================================ About you

    void aboutForm() {
        Ledger L = L();
        if (L == null || !L.loaded) return;
        Plan p = Plan.of(L);
        java.util.Map<String, String> prof = L.w.plan;
        LinearLayout b = a.openPage("About you");
        w.hint(b, "Kharcha uses these to work out your plan. Leave a box empty and it uses your entries instead.");

        EditText income = w.labeled(b, "Monthly take-home pay", w.money(p.income.signum() > 0 && !"you".equals(p.incomeFrom)
                ? "About " + L.cmp(p.income) + " from your entries" : L.currency + "0"));
        income.setText(prof.getOrDefault("income", ""));
        EditText costs = w.labeled(b, "What a normal month costs you", w.money("ledger".equals(p.costsFrom)
                ? "About " + L.cmp(p.costs) + " from your entries" : L.currency + "0"));
        costs.setText(prof.getOrDefault("costs", ""));
        w.hint(b, "Rent, food, bills, EMIs, travel: everything you spend in a usual month.");

        final String[] save = {prof.getOrDefault("save", Plan.DEFAULT_SAVE)};
        boolean fixedNow = !save[0].endsWith("%");
        final String[] saveChip = {fixedNow ? "fixed" : save[0]};
        b.addView(u.label("Set aside each month, before spending"));
        EditText fixed = w.money(L.currency + "0");
        if (fixedNow) fixed.setText(save[0]);
        fixed.setVisibility(fixedNow ? View.VISIBLE : View.GONE);
        if (!Arrays.asList("10%", "20%", "30%", "fixed").contains(saveChip[0])) {
            saveChip[0] = "fixed";             // e.g. 25% typed on the laptop: show it as it is
            fixed.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
            fixed.setText(save[0]);
            fixed.setVisibility(View.VISIBLE);
        }
        b.addView(w.pairs(SAVE, () -> saveChip[0], v -> {
            saveChip[0] = v;
            fixed.setVisibility("fixed".equals(v) ? View.VISIBLE : View.GONE);
            if ("fixed".equals(v)) w.focus(fixed);
        }));
        b.addView(fixed);
        w.hint(b, "20% is a good start. Some people pick a fixed amount, like " + L.fmt(new BigDecimal(10000)) + " a month.");

        final String[] family = {prof.getOrDefault("family", "1")};
        b.addView(u.label("People your health insurance must cover"));
        b.addView(w.pairs(FAMILY, () -> family[0], v -> family[0] = v));

        final String[] dep = {prof.getOrDefault("dependents", "")};
        b.addView(u.label("Does anyone depend on your income?"));
        b.addView(w.pairs(YES_NO, () -> dep[0], v -> dep[0] = v));
        w.hint(b, "A partner, children or parents who would struggle without it. This decides if you need term insurance.");

        final String[] months = {prof.getOrDefault("months", "6")};
        b.addView(u.label("Full emergency fund"));
        b.addView(w.pairs(MONTHS, () -> months[0], v -> months[0] = v));
        w.hint(b, "6 months suits a steady salary. Pick more if your income is irregular or you're the only earner.");

        List<String> pots = emergencyCandidates();
        final String[] ef = {p.emergency.isEmpty() ? "" : p.emergency.get(0)};
        if (!pots.isEmpty()) {
            b.addView(u.label("Emergency fund is kept in"));
            b.addView(a.chipRow(pots, () -> ef[0], v -> ef[0] = v));
        }

        EditText work = w.labeled(b, "Health cover from work (optional)", w.money(L.currency + "0"));
        work.setText(prof.getOrDefault("work_health", ""));
        w.hint(b, "Shown for reference. Kharcha still suggests your own policy, because work cover ends with the job.");

        TextView err = w.error(b);
        TextView go = u.primary("Save");
        b.addView(go);
        go.setOnClickListener(v -> {
            String in = plainOrEmpty(income), co = plainOrEmpty(costs), wk = plainOrEmpty(work);
            if (in == null || co == null || wk == null) { err.setText("Amounts must be numbers."); return; }
            String s = saveChip[0];
            if ("fixed".equals(s)) {
                String t = fixed.getText().toString().trim().replace(",", "");
                Object[] r = Plan.parseSave(t);
                BigDecimal n = (BigDecimal) r[1];
                if (t.isEmpty() || n.signum() <= 0 || ((Boolean) r[0] && n.compareTo(new BigDecimal(90)) > 0)) {
                    err.setText("Enter how much to set aside each month.");
                    return;
                }
                s = (Boolean) r[0] ? Ledger.plain(n) + "%" : Ledger.plain(n);
            }
            a.closePage();
            a.queue("plan_save", MainActivity.fields("income", in, "costs", co, "save", s, "family", family[0],
                    "dependents", dep[0], "months", months[0], "emergency", ef[0], "work_health", wk), "Update your plan");
        });
    }

    /** "" when empty, the number when it is one, null when it isn't. */
    private static String plainOrEmpty(EditText e) {
        String t = e.getText().toString().trim();
        if (t.isEmpty()) return "";
        BigDecimal v = Ledger.parse(t);
        return v == null || v.signum() < 0 ? null : Ledger.plain(v);
    }

    private void savePlan(String key, String value) {
        a.closeAllPages();
        a.queue("plan_save", MainActivity.fields(key, value), "Update your plan");
    }

    // ================================================================ moving money

    /** Accounts that can hold an emergency fund: bank, savings, cash, FD/RD; not cards, loans or shares. */
    private List<String> emergencyCandidates() {
        List<String> out = new ArrayList<>();
        for (Ledger.Account x : L().accounts) {
            String t = x.type.toLowerCase(java.util.Locale.ROOT);
            if (!x.closed && ("cash".equals(x.cls()) || "fd".equals(t) || "rd".equals(t))) out.add(x.name);
        }
        return out;
    }

    void chooseEmergency() {
        Ledger L = L();
        List<String> names = emergencyCandidates();
        String fresh = "Emergency fund";
        for (int i = 2; L.account(fresh) != null; i++) fresh = "Emergency fund " + i;
        final String newName = fresh;
        List<String> items = new ArrayList<>(names);
        items.add("New savings account: " + newName);
        new AlertDialog.Builder(a).setTitle("Where is your emergency fund kept?")
                .setItems(items.toArray(new String[0]), (d, i) -> {
                    if (i < names.size()) {
                        savePlan("emergency", names.get(i));
                    } else {
                        a.closeAllPages();
                        Store.addOp(a, "account_add", MainActivity.fields("name", newName, "type", "savings", "opening", "0"),
                                "Add account " + newName);
                        a.queue("plan_save", MainActivity.fields("emergency", newName), "Update your plan");
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** Opens a transfer from where your income lands to `to`, ready to save. */
    void move(String to, BigDecimal amount, String note) {
        Ledger L = L();
        String from = "", month = LocalDate.now().toString().substring(0, 7), latest = "";
        for (Ledger.Tx t : L.txs) {
            if ("income".equals(t.type) && t.date.startsWith(month) && t.date.compareTo(latest) >= 0
                    && L.account(t.account) != null && !t.account.equals(to)) {
                latest = t.date;
                from = t.account;
            }
        }
        if (from.isEmpty() && !L.defaultAccount.isEmpty() && !L.defaultAccount.equals(to)) from = L.defaultAccount;
        if (from.isEmpty()) {
            for (Ledger.Account x : L.accounts) if ("bank".equalsIgnoreCase(x.type) && !x.name.equals(to)) { from = x.name; break; }
        }
        a.openTransfer(from, to, amount, note);
    }

    // ================================================================ bits

    private View bar(float frac, boolean done) {
        frac = Math.max(0, Math.min(1, frac));
        LinearLayout track = new LinearLayout(a);
        track.setBackground(u.rounded(u.line, u.dp(3), 0));
        track.setClipToOutline(true);
        View fill = new View(a);
        fill.setBackgroundColor(done ? u.good : u.accent);
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, frac));
        track.addView(new View(a), new LinearLayout.LayoutParams(0, -1, 1f - frac));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, u.dp(6));
        lp.topMargin = u.dp(10);
        track.setLayoutParams(lp);
        return track;
    }

    private TextView smallLink(String s) {
        TextView t = u.link(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(u.dp(10), u.dp(4), 0, u.dp(4));
        return t;
    }

    private TextView inlineLink(String s, Runnable r) {
        TextView t = u.link(s);
        t.setGravity(Gravity.START);
        t.setPadding(0, u.dp(12), u.dp(12), u.dp(2));
        t.setOnClickListener(v -> r.run());
        t.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        return t;
    }

    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, u.dp(1) / 2));
        lp.topMargin = u.dp(14);
        lp.bottomMargin = u.dp(12);
        return lp;
    }
}
