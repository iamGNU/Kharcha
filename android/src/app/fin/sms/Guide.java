package app.fin.sms;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The guided start: explains the money plan's steps in plain words, asks the few answers the plan needs, then
 * shows the plan with your own numbers. One question per page; back goes to the one before. Answers are saved as
 * the usual changes (accounts, plan answers, policies), so with a laptop they reach fin.py the same way.
 */
final class Guide {
    private static final String[] ORDER = {"starter", "health", "term", "debt", "full", "invest"};
    private static final String NEW = "\u0001new", NONE = "\u0001none";
    private static final long DAY = 24L * 3600 * 1000;

    private final MainActivity a;
    private final Ui u;
    private final WealthUi w;

    // the answers so far ("" = not answered)
    private String income, costs, steady, family, dependents, save, efWhere, efAmount, health, healthCover, workCover,
            term, termCover, bankName, bankBalance, cash, cardDue, monthsBefore;
    private boolean newUser;

    Guide(MainActivity a, WealthUi w) {
        this.a = a;
        this.u = a.u;
        this.w = w;
    }

    private Ledger L() { return a.L; }

    // ================================================================ when to offer it

    /** Not done or put off yet, and the plan doesn't know your income: worth offering on Home. */
    boolean wanted() {
        Ledger L = L();
        if (L == null || !L.loaded || Store.prefs(a).getBoolean("guide_done", false)) return false;
        if (System.currentTimeMillis() < Store.prefs(a).getLong("guide_snooze", 0)) return false;
        return !L.w.plan.containsKey("income");
    }

    /** Home: an invitation to the guide (a new phone gets "add an account" as the other way in). */
    void homeCard() {
        Ledger L = L();
        LinearLayout card = u.card();
        card.setBackground(u.pressable(u.tint, u.dp(16), 0));
        LinearLayout top = u.hrow();
        top.setGravity(Gravity.TOP);
        top.addView(a.g.avatar("🧭", null, 40));
        LinearLayout text = u.vcol();
        text.addView(Ui.medium(u.tv(L.accounts.isEmpty() ? "Set up Kharcha in 2 minutes" : "Get your money plan", 16, u.text)));
        TextView t = u.tv("A few quick questions, then Kharcha tells you what to do with your money, step by step: "
                + "emergency fund, insurance, then investing.", 14, u.muted);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, u.dp(2), 0, 0);
        text.addView(t);
        top.addView(text, Ui.weight(1));
        card.addView(top);
        LinearLayout row = u.hrow();
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(0, u.dp(8), 0, 0);
        TextView later = u.link(L.accounts.isEmpty() ? "Just add an account" : "Not now");
        later.setTextColor(u.muted);
        later.setOnClickListener(v -> {
            if (L.accounts.isEmpty()) { a.openAccountForm(); return; }
            Store.prefs(a).edit().putLong("guide_snooze", System.currentTimeMillis() + 7 * DAY).apply();
            a.refresh();
        });
        TextView go = u.link("Start");
        go.setOnClickListener(v -> start());
        row.addView(later);
        row.addView(go);
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        a.content.addView(card);
    }

    // ================================================================ the questions

    /** Starts from the answers Kharcha already has, so going through it again changes only what you change. */
    void start() {
        Ledger L = L();
        if (L == null || !L.loaded) return;
        Map<String, String> prof = L.w.plan;
        income = prof.getOrDefault("income", "");
        costs = prof.getOrDefault("costs", "");
        monthsBefore = prof.getOrDefault("months", "");
        steady = monthsBefore.isEmpty() ? "" : "6".equals(monthsBefore) ? "yes" : "no";
        family = prof.getOrDefault("family", "1");
        dependents = prof.getOrDefault("dependents", "");
        save = prof.getOrDefault("save", "");
        Plan p = Plan.of(L);
        efWhere = p.emergency.isEmpty() ? "" : p.emergency.get(0);
        efAmount = "";
        health = "";
        healthCover = "";
        workCover = prof.getOrDefault("work_health", "");
        term = "";
        termCover = "";
        bankName = "";
        bankBalance = "";
        cash = "";
        cardDue = "";
        newUser = L.accounts.isEmpty();
        intro();
    }

    private List<String> screens() {
        List<String> s = new ArrayList<>();
        s.add("income");
        s.add("costs");
        if (newUser) s.add("money");
        s.add("emergency");
        s.add("family");
        s.add("health");
        if ("yes".equals(dependents)) s.add("term");
        s.add("save");
        return s;
    }

    private void next(String after) {
        List<String> s = screens();
        int i = after == null ? 0 : s.indexOf(after) + 1;
        if (i >= s.size()) { finish(); return; }
        switch (s.get(i)) {
            case "income": incomePage(); break;
            case "costs": costsPage(); break;
            case "money": moneyPage(); break;
            case "emergency": emergencyPage(); break;
            case "family": familyPage(); break;
            case "health": healthPage(); break;
            case "term": termPage(); break;
            default: savePage();
        }
    }

    /** A question page: the progress, an icon and a title. */
    private LinearLayout page(String key, String emoji, String title) {
        TextView later = u.link("Later");
        later.setTextColor(u.muted);
        later.setOnClickListener(v -> leave());
        LinearLayout b = a.openPage("Your money plan", later);
        List<String> s = screens();
        int at = s.indexOf(key) + 1;
        TextView step = u.tv("Question " + at + " of " + s.size(), 13, u.muted);
        b.addView(step);
        b.addView(progress(at / (float) s.size()));
        LinearLayout head = u.hrow();
        head.setPadding(0, u.dp(20), 0, 0);
        head.addView(a.g.avatar(emoji, null, 48));
        TextView t = Ui.medium(u.tv(title, 22, u.text));
        t.setAccessibilityHeading(true);
        head.addView(t, Ui.weight(1));
        b.addView(head);
        return b;
    }

    private void leave() {
        boolean again = Store.prefs(a).getBoolean("guide_done", false) || L().w.plan.containsKey("income");
        new AlertDialog.Builder(a).setMessage(again ? "Stop here? Nothing changes until you reach the end."
                        : "Finish later? Your answers aren't saved until the end. Kharcha will offer the guide again on Home.")
                .setNegativeButton("Keep going", null)
                .setPositiveButton("Later", (d, x) -> {
                    Store.prefs(a).edit().putLong("guide_snooze", System.currentTimeMillis() + DAY).apply();
                    a.closeAllPages();
                }).show();
    }

    private View progress(float frac) {
        LinearLayout track = new LinearLayout(a);
        track.setBackground(u.rounded(u.line, u.dp(2), 0));
        track.setClipToOutline(true);
        View fill = new View(a);
        fill.setBackgroundColor(u.accent);
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, frac));
        track.addView(new View(a), new LinearLayout.LayoutParams(0, -1, 1f - frac));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, u.dp(4));
        lp.topMargin = u.dp(6);
        track.setLayoutParams(lp);
        track.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return track;
    }

    /** Plain words under a title. */
    private void say(LinearLayout b, String s) {
        TextView t = u.tv(s, 15, u.text);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, u.dp(14), 0, 0);
        b.addView(t);
    }

    /** A tinted box that explains an idea before the question about it. */
    private void explain(LinearLayout b, String... lines) {
        LinearLayout box = u.vcol();
        box.setBackground(u.rounded(u.tint, u.dp(14), 0));
        box.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(14));
        for (int i = 0; i < lines.length; i++) {
            TextView t = u.tv(lines[i], 15, u.text);
            t.setLineSpacing(0, 1.2f);
            if (i > 0) t.setPadding(0, u.dp(8), 0, 0);
            box.addView(t);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = u.dp(16);
        b.addView(box, lp);
    }

    private TextView nextButton(LinearLayout b, String label) {
        TextView go = u.primary(label);
        ((LinearLayout.LayoutParams) go.getLayoutParams()).topMargin = u.dp(28);
        b.addView(go);
        return go;
    }

    private TextView skipLink(LinearLayout b, String label, Runnable r) {
        TextView t = u.link(label);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(v -> r.run());
        b.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    /** "" when empty, the plain number, or null when it isn't one. */
    private static String amount(EditText e) {
        String t = e.getText().toString().trim();
        if (t.isEmpty()) return "";
        BigDecimal v = Ledger.parse(t);
        return v == null || v.signum() < 0 ? null : Ledger.plain(v);
    }

    private static BigDecimal num(String s) {
        BigDecimal v = s == null || s.isEmpty() ? null : Ledger.parse(s);
        return v == null ? BigDecimal.ZERO : v;
    }

    private EditText moneyField(LinearLayout b, String label, String value, String hint) {
        EditText e = w.labeled(b, label, w.money(hint == null ? L().currency + "0" : hint));
        if (value != null && !value.isEmpty()) e.setText(value);
        return e;
    }

    // ---------------------------------------------------------------- 0: the six steps

    private void intro() {
        TextView later = u.link("Not now");
        later.setTextColor(u.muted);
        later.setOnClickListener(v -> {
            Store.prefs(a).edit().putLong("guide_snooze", System.currentTimeMillis() + DAY).apply();
            a.closeAllPages();
        });
        LinearLayout b = a.openPage("Your money plan", later);
        TextView t = Ui.medium(u.tv("Let's make your money plan", 24, u.text));
        t.setAccessibilityHeading(true);
        t.setPadding(0, u.dp(8), 0, 0);
        b.addView(t);
        say(b, "Good money advice agrees on an order: first protect yourself from surprises, then grow your money. "
                + "Answer a few questions and Kharcha tells you which step you're on and exactly what to do.");
        View path = a.g.ladder(ORDER, new String[]{"open", "open", "open", "open", "open", "open"}, 0);
        ((LinearLayout.LayoutParams) path.getLayoutParams()).topMargin = u.dp(20);
        b.addView(path);
        String[][] steps = {
                {"starter", "A month of costs for surprises, before anything else"},
                {"health", "So one hospital bill doesn't wipe out your savings"},
                {"term", "Only if someone depends on your income"},
                {"debt", "Card interest is 30–48% a year: clear it first"},
                {"full", "Six months of costs, kept untouched"},
                {"invest", "Then your money grows: goals, then financial freedom"}};
        for (int i = 0; i < steps.length; i++) {
            LinearLayout r = u.hrow();
            r.setPadding(0, u.dp(i == 0 ? 16 : 10), 0, 0);
            r.addView(a.g.avatar(Gfx.stepEmoji(steps[i][0]), null, 36));
            LinearLayout col = u.vcol();
            col.addView(Ui.medium(u.tv((i + 1) + ". " + Plan.TITLE.get(steps[i][0]), 15, u.text)));
            TextView s = u.tv(steps[i][1], 13, u.muted);
            s.setLineSpacing(0, 1.1f);
            col.addView(s);
            r.addView(col, Ui.weight(1));
            b.addView(r);
        }
        TextView note = w.small("No AI and nothing online: Kharcha uses fixed rules from common financial planning advice. "
                + "Your answers stay with your finances.", u.muted, 18);
        note.setLineSpacing(0, 1.15f);
        b.addView(note);
        nextButton(b, "Let's start").setOnClickListener(v -> next(null));
    }

    // ---------------------------------------------------------------- 1: income

    private void incomePage() {
        Ledger L = L();
        LinearLayout b = page("income", "💼", "How much reaches your bank each month?");
        say(b, "Your take-home pay, after tax and PF. If it changes, use a usual month.");
        BigDecimal est = Plan.incomeEstimate(L, java.time.LocalDate.now());
        EditText in = moneyField(b, "Monthly take-home", income,
                est.signum() > 0 ? "About " + L.cmp(est) + " from your entries" : null);
        final String[] st = {steady};
        b.addView(u.label("Is it about the same every month?"));
        b.addView(w.pairs(new String[][]{{"Yes, a steady salary", "yes"}, {"No, it changes", "no"}}, () -> st[0], v -> st[0] = v));
        w.hint(b, "This sets the size of your emergency fund: 6 months of costs for a steady salary, 9 if it changes.");
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            String x = amount(in);
            if (x == null) { err.setText("Enter an amount, like 40000."); return; }
            income = x;
            steady = st[0];
            next("income");
        });
        skipLink(b, "I'd rather not say", () -> { steady = st[0]; next("income"); });
        if (income.isEmpty()) w.focus(in);
    }

    // ---------------------------------------------------------------- 2: costs

    private void costsPage() {
        Ledger L = L();
        LinearLayout b = page("costs", "🧾", "What does a normal month cost you?");
        say(b, "Rent, food, bills, travel, EMIs, money for family: everything you spend in a usual month.");
        EditText in = moneyField(b, "A normal month", costs, null);
        TextView left = u.tv("", 14, u.muted);
        left.setLineSpacing(0, 1.15f);
        left.setPadding(0, u.dp(10), 0, 0);
        b.addView(left);
        Runnable update = () -> {
            String c = amount(in);
            BigDecimal inc = num(income), co = c == null ? BigDecimal.ZERO : num(c);
            if (inc.signum() <= 0 || co.signum() <= 0) { left.setText(""); return; }
            BigDecimal room = inc.subtract(co);
            if (room.signum() <= 0) {
                left.setTextColor(u.warn);
                left.setText("That's all you earn or more. The plan starts by finding a little to set aside.");
            } else {
                left.setTextColor(u.muted);
                left.setText("That leaves about " + L.cmp(room) + " a month to save.");
            }
        };
        in.addTextChangedListener(new MainActivity.Watcher(x -> update.run()));
        update.run();
        w.hint(b, "Your emergency fund is counted in months of these costs.");
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            String x = amount(in);
            if (x == null) { err.setText("Enter an amount, like 25000."); return; }
            costs = x;
            next("costs");
        });
        skipLink(b, "Not sure: work it out from what I add", () -> next("costs"));
        if (costs.isEmpty()) w.focus(in);
    }

    // ---------------------------------------------------------------- 3: where the money is (a new phone)

    private void moneyPage() {
        LinearLayout b = page("money", "🏦", "Where is your money now?");
        say(b, "Add what you have today, so Kharcha knows what you can really spend. You can add more accounts later in Wealth.");
        EditText name = w.labeled(b, "Your main bank account", u.field("e.g. HDFC Savings"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setText(bankName.isEmpty() ? "Bank" : bankName);
        EditText bal = moneyField(b, "Money in it now", bankBalance, null);
        EditText cs = moneyField(b, "Cash in hand (optional)", cash, null);
        EditText cd = moneyField(b, "Credit card bill not paid yet (optional)", cardDue, null);
        w.hint(b, "Leave the card empty if you don't have one or it's all paid.");
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            String n = name.getText().toString().trim(), x = amount(bal), c = amount(cs), d = amount(cd);
            if (n.isEmpty()) { err.setText("Give the account a name."); return; }
            if (x == null || c == null || d == null) { err.setText("Amounts must be numbers."); return; }
            if (n.equalsIgnoreCase("Cash") || n.equalsIgnoreCase("Credit card")) { err.setText("Pick another name for the bank account."); return; }
            bankName = n;
            bankBalance = x;
            cash = c;
            cardDue = d;
            next("money");
        });
        w.focus(bal);
    }

    // ---------------------------------------------------------------- 4: emergency fund

    private void emergencyPage() {
        Ledger L = L();
        LinearLayout b = page("emergency", "☂️", "Emergency fund");
        BigDecimal co = num(costs);
        int months = "no".equals(steady) ? 9 : 6;
        String first = co.signum() > 0 ? "Your first target is one month of costs, " + L.fmt(Plan.up(co, 1000))
                + ". Then grow it to " + months + " months, " + L.fmt(Plan.up(co.multiply(BigDecimal.valueOf(months)), 1000)) + "."
                : "Your first target is one month of costs. Then grow it to " + months + " months.";
        explain(b, "Money kept only for surprises: losing a job, a hospital bill, a broken phone. "
                        + "With it, a bad month doesn't turn into debt.",
                first,
                "Keep it where you can reach it the same day, like a savings account or a sweep-in FD. Never in shares.");
        b.addView(u.label("Do you have money kept aside for emergencies?"));
        List<String[]> opts = new ArrayList<>();
        for (Ledger.Account x : L.accounts) {
            String t = x.type.toLowerCase(java.util.Locale.ROOT);
            if (!x.closed && ("cash".equals(x.cls()) || "fd".equals(t) || "rd".equals(t))) {
                opts.add(new String[]{"In " + x.name, x.name});
            }
        }
        opts.add(new String[]{opts.isEmpty() ? "Yes" : "Somewhere else", NEW});
        opts.add(new String[]{"Not yet: start one", NONE});
        final String[] pick = {efWhere};
        LinearLayout more = u.vcol();
        EditText amt = moneyField(more, "How much is in it?", efAmount, null);
        TextView now = w.small("", u.muted, 10);
        more.addView(now);
        Runnable shown = () -> {
            boolean isNew = NEW.equals(pick[0]);
            ((View) amt).setVisibility(isNew ? View.VISIBLE : View.GONE);
            more.getChildAt(0).setVisibility(isNew ? View.VISIBLE : View.GONE);      // its label
            Ledger.Account acc = pick[0].isEmpty() || pick[0].startsWith("\u0001") ? null : L.account(pick[0]);
            if (acc != null) now.setText(L.fmt(acc.value) + " in " + acc.name + " now. Kharcha counts it as your emergency fund.");
            else if (NONE.equals(pick[0])) now.setText("Kharcha adds an empty account called " + freshName()
                    + ". Move money into it when you can: the plan tells you how much.");
            else if (isNew) now.setText("Kharcha adds it as its own account, " + freshName()
                    + (newUser ? ", apart from the bank balance you entered." : "."));
            else now.setText("");
        };
        b.addView(w.pairs(opts.toArray(new String[0][]), () -> pick[0], v -> { pick[0] = v; shown.run(); }));
        b.addView(more);
        shown.run();
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            if (pick[0].isEmpty()) { err.setText("Pick one, or skip this question."); return; }
            String x = amount(amt);
            if (NEW.equals(pick[0]) && (x == null || x.isEmpty())) { err.setText("Enter how much is in it."); return; }
            efWhere = pick[0];
            efAmount = x == null ? "" : x;
            next("emergency");
        });
        skipLink(b, "Skip this question", () -> next("emergency"));
    }

    private String freshName() {
        String n = "Emergency fund";
        for (int i = 2; L().account(n) != null; i++) n = "Emergency fund " + i;
        return n;
    }

    // ---------------------------------------------------------------- 5: family

    private void familyPage() {
        LinearLayout b = page("family", "👪", "Who depends on you?");
        final String[] fam = {family}, dep = {dependents};
        b.addView(u.label("People your health insurance should cover"));
        b.addView(w.pairs(new String[][]{{"Just me", "1"}, {"2", "2"}, {"3", "3"}, {"4", "4"}, {"5", "5"}, {"6", "6"}},
                () -> fam[0], v -> fam[0] = v));
        w.hint(b, "You, plus a partner, children or parents whose hospital bills you would pay.");
        b.addView(u.label("Does anyone depend on your income?"));
        b.addView(w.pairs(new String[][]{{"Yes", "yes"}, {"No", "no"}}, () -> dep[0], v -> dep[0] = v));
        w.hint(b, "A partner, children or parents who would struggle without your income. If yes, you need term insurance.");
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            if (dep[0].isEmpty()) { err.setText("Answer yes or no, or skip this question."); return; }
            family = fam[0];
            dependents = dep[0];
            next("family");
        });
        skipLink(b, "Skip this question", () -> { family = fam[0]; next("family"); });
    }

    // ---------------------------------------------------------------- 6: health insurance

    private void healthPage() {
        Ledger L = L();
        LinearLayout b = page("health", "🩺", "Health insurance");
        int fam = (int) num(family).longValue();
        BigDecimal want = fam <= 1 ? Plan.HEALTH_ONE : Plan.HEALTH_FAMILY;
        explain(b, "One hospital stay can cost lakhs. Health insurance pays the bill, so your savings stay safe.",
                "Cover from work is a bonus, not a plan: it ends when the job does. Kharcha suggests your own cover of at least "
                        + L.cmp(want) + (fam <= 1 ? " for you." : " for your family of " + fam + "."));
        BigDecimal sum = BigDecimal.ZERO;
        for (Wealth.Policy p : L.w.policies) if ("health".equals(p.type)) sum = sum.add(p.cover);
        final BigDecimal have = sum;
        final String[] kind = {health}, cover = {healthCover};
        LinearLayout own = u.vcol(), work = u.vcol();
        EditText other = w.money(L.currency + "0");
        EditText fromWork;
        if (have.signum() > 0) {
            b.addView(w.small("You've added " + L.fmt(have) + " of your own cover already.", u.text, 16));
            kind[0] = "own";
        } else {
            b.addView(u.label("Do you have health insurance now?"));
            String[][] kinds = {{"My own policy", "own"}, {"Only from work", "work"}, {"Both", "both"}, {"No", "none"}};
            own.addView(u.label("Your own cover"));
            String[][] covers = {{"₹5 lakh", "500000"}, {"₹10 lakh", "1000000"}, {"₹25 lakh", "2500000"}, {"Another amount", "other"}};
            own.addView(w.pairs(covers, () -> cover[0], v -> {
                cover[0] = v;
                other.setVisibility("other".equals(v) ? View.VISIBLE : View.GONE);
                if ("other".equals(v)) w.focus(other);
            }));
            other.setVisibility("other".equals(cover[0]) ? View.VISIBLE : View.GONE);
            own.addView(other);
            Runnable shown = () -> {
                own.setVisibility("own".equals(kind[0]) || "both".equals(kind[0]) ? View.VISIBLE : View.GONE);
                work.setVisibility("work".equals(kind[0]) || "both".equals(kind[0]) ? View.VISIBLE : View.GONE);
            };
            b.addView(w.pairs(kinds, () -> kind[0], v -> { kind[0] = v; shown.run(); }));
            b.addView(own);
            shown.run();
        }
        fromWork = moneyField(work, "Cover from work (optional)", workCover, null);
        if (have.signum() > 0) work.setVisibility(View.VISIBLE);
        b.addView(work);
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            String wk = amount(fromWork);
            if (wk == null) { err.setText("Amounts must be numbers."); return; }
            if (kind[0].isEmpty()) { err.setText("Pick one, or skip this question."); return; }
            String c = "other".equals(cover[0]) ? amount(other) : cover[0];
            boolean ownCover = "own".equals(kind[0]) || "both".equals(kind[0]);
            if (ownCover && have.signum() <= 0 && (c == null || c.isEmpty() || num(c).signum() <= 0)) {
                err.setText("Pick your cover, or the closest amount.");
                return;
            }
            health = have.signum() > 0 ? "" : kind[0];
            healthCover = ownCover && have.signum() <= 0 ? c : "";
            workCover = work.getVisibility() == View.VISIBLE ? wk : workCover;
            next("health");
        });
        skipLink(b, "Skip this question", () -> next("health"));
    }

    // ---------------------------------------------------------------- 7: term insurance (someone depends on you)

    private void termPage() {
        Ledger L = L();
        LinearLayout b = page("term", "🛡️", "Term insurance");
        BigDecimal inc = num(income);
        explain(b, "If someone lives on your income, a term plan pays them if you die. A plain term plan is cheap, "
                        + "especially when you're young.",
                (inc.signum() > 0 ? "Kharcha suggests about " + L.cmp(Plan.up(inc.multiply(BigDecimal.valueOf(12L * Plan.TERM_TIMES)), 500000))
                        + " of cover: 10 years of your income. " : "")
                        + "Skip plans that mix insurance with investing (endowment, money-back, ULIP): less cover, low returns.");
        BigDecimal sum = BigDecimal.ZERO;
        for (Wealth.Policy p : L.w.policies) if ("term".equals(p.type) || "life".equals(p.type)) sum = sum.add(p.cover);
        final BigDecimal have = sum;
        final String[] has = {term};
        LinearLayout more = u.vcol();
        EditText cover = moneyField(more, "Its cover", termCover, null);
        if (have.signum() > 0) {
            b.addView(w.small("You've added " + L.fmt(have) + " of life cover already.", u.text, 16));
        } else {
            b.addView(u.label("Do you have a term plan?"));
            b.addView(w.pairs(new String[][]{{"Yes", "yes"}, {"No", "no"}}, () -> has[0], v -> {
                has[0] = v;
                more.setVisibility("yes".equals(v) ? View.VISIBLE : View.GONE);
                if ("yes".equals(v)) w.focus(cover);
            }));
            more.setVisibility("yes".equals(has[0]) ? View.VISIBLE : View.GONE);
            b.addView(more);
        }
        TextView err = w.error(b);
        nextButton(b, "Next").setOnClickListener(v -> {
            if (have.signum() > 0) { next("term"); return; }
            if (has[0].isEmpty()) { err.setText("Answer yes or no, or skip this question."); return; }
            String c = amount(cover);
            if ("yes".equals(has[0]) && (c == null || c.isEmpty() || num(c).signum() <= 0)) { err.setText("Enter its cover."); return; }
            term = has[0];
            termCover = "yes".equals(has[0]) ? c : "";
            next("term");
        });
        skipLink(b, "Skip this question", () -> next("term"));
    }

    // ---------------------------------------------------------------- 8: pay yourself first

    private void savePage() {
        Ledger L = L();
        LinearLayout b = page("save", "🐷", "Pay yourself first");
        explain(b, "On payday, move your savings out first, then spend what's left. It's the habit that makes "
                + "everything else in the plan work.");
        BigDecimal inc = num(income), co = num(costs);
        String suggest = "20%";
        String why = "20% is a good start.";
        if (inc.signum() > 0 && co.signum() > 0) {
            BigDecimal room = inc.subtract(co);
            double share = room.doubleValue() / inc.doubleValue();
            if (share < 0.1) {
                suggest = "10%";
                why = "Your costs leave little room, so start with 10% and raise it when you can.";
            } else if (share < 0.2) {
                suggest = "10%";
                why = "Your costs leave about " + L.cmp(room) + " a month, so 10% is a comfortable start.";
            } else {
                why = "Your costs leave about " + L.cmp(room) + " a month, so 20% fits.";
            }
        }
        final String rec = suggest;
        String[] pcts = {"10%", "20%", "30%"};
        List<String[]> opts = new ArrayList<>();
        for (String pc : pcts) {
            String label = pc + (inc.signum() > 0 ? " · " + L.cmp(Plan.saveTarget(pc, inc)) : "") + (pc.equals(rec) ? " (suggested)" : "");
            opts.add(new String[]{label, pc});
        }
        opts.add(new String[]{"Fixed amount", "fixed"});
        boolean fixedNow = !save.isEmpty() && !save.endsWith("%");
        final String[] pick = {save.isEmpty() ? rec : fixedNow ? "fixed" : save};
        EditText fixed = w.money(L.currency + "0");
        if (fixedNow) fixed.setText(save);
        fixed.setVisibility(fixedNow ? View.VISIBLE : View.GONE);
        b.addView(u.label("Set aside each month, before spending"));
        b.addView(w.pairs(opts.toArray(new String[0][]), () -> pick[0], v -> {
            pick[0] = v;
            fixed.setVisibility("fixed".equals(v) ? View.VISIBLE : View.GONE);
            if ("fixed".equals(v)) w.focus(fixed);
        }));
        b.addView(fixed);
        w.hint(b, why + " The money goes down the plan's steps in order: emergency fund first.");
        TextView err = w.error(b);
        nextButton(b, "See my plan").setOnClickListener(v -> {
            String s = pick[0];
            if ("fixed".equals(s)) {
                String x = amount(fixed);
                if (x == null || x.isEmpty() || num(x).signum() <= 0) { err.setText("Enter how much to set aside each month."); return; }
                s = x;
            } else if (!s.endsWith("%")) {
                s = rec;                                   // e.g. 25% typed on the laptop and left as it was
            }
            save = s;
            finish();
        });
    }

    // ================================================================ saving it, then the plan

    private void finish() {
        Ledger L = L();
        List<Object[]> ops = new ArrayList<>();               // kind, fields, label
        if (newUser) {
            ops.add(new Object[]{"account_add", MainActivity.fields("name", bankName, "type", "bank",
                    "opening", bankBalance.isEmpty() ? "0" : bankBalance), "New account " + bankName});
            if (!cash.isEmpty()) {
                ops.add(new Object[]{"account_add", MainActivity.fields("name", "Cash", "type", "cash", "opening", cash), "New account Cash"});
            }
            if (num(cardDue).signum() > 0) {
                ops.add(new Object[]{"account_add", MainActivity.fields("name", "Credit card", "type", "card",
                        "opening", num(cardDue).negate().toPlainString()), "New account Credit card"});
            }
        }
        String ef = efWhere;
        if (NEW.equals(efWhere) || NONE.equals(efWhere)) {
            ef = freshName();
            ops.add(new Object[]{"account_add", MainActivity.fields("name", ef, "type", "savings",
                    "opening", NEW.equals(efWhere) && !efAmount.isEmpty() ? efAmount : "0"), "New account " + ef});
        }
        JSONObject plan = new JSONObject();
        if (!income.isEmpty()) MainActivity.put(plan, "income", income);
        if (!costs.isEmpty()) MainActivity.put(plan, "costs", costs);
        String months = "no".equals(steady) ? "9" : "yes".equals(steady) ? "6" : "";
        boolean monthsSame = monthsBefore.isEmpty() ? false : ("6".equals(monthsBefore) ? "yes" : "no").equals(steady);
        if (!months.isEmpty() && !monthsSame) MainActivity.put(plan, "months", months);
        if (!family.isEmpty()) MainActivity.put(plan, "family", family);
        if (!dependents.isEmpty()) MainActivity.put(plan, "dependents", dependents);
        if (!save.isEmpty()) MainActivity.put(plan, "save", save);
        if (!ef.isEmpty()) MainActivity.put(plan, "emergency", ef);
        if (!workCover.isEmpty()) MainActivity.put(plan, "work_health", workCover);
        if (plan.length() > 0) ops.add(new Object[]{"plan_save", plan, "Update your plan"});
        if (!healthCover.isEmpty()) {
            ops.add(new Object[]{"policy_save", MainActivity.fields("name", "Health insurance", "type", "health",
                    "cover", healthCover, "every", "yearly"), "Policy Health insurance"});
        }
        if (!termCover.isEmpty()) {
            ops.add(new Object[]{"policy_save", MainActivity.fields("name", "Term plan", "type", "term",
                    "cover", termCover, "every", "yearly"), "Policy Term plan"});
        }
        for (Object[] o : ops) Store.addOp(a, (String) o[0], (JSONObject) o[1], (String) o[2]);
        Store.prefs(a).edit().putBoolean("guide_done", true).remove("guide_snooze").apply();
        a.closeAllPages();
        if (!ops.isEmpty()) a.changed();
        planPage();
    }

    /** The plan with your numbers: the path, the step to do now and why, the rest in order, and this month. */
    void planPage() {
        Ledger L = L();
        Plan p = Plan.of(L);
        LinearLayout b = a.openPage("Your plan");
        TextView t = Ui.medium(u.tv("Here's your plan", 24, u.text));
        t.setAccessibilityHeading(true);
        t.setPadding(0, u.dp(8), 0, 0);
        b.addView(t);
        say(b, "Do the steps in order. Kharcha keeps this up to date as you add what you earn, spend and save.");
        String[] states = new String[ORDER.length];
        int cur = -1;
        for (int i = 0; i < ORDER.length; i++) {
            Plan.Step s = p.step(ORDER[i]);
            states[i] = s == null ? "open" : s.status;
            if (ORDER[i].equals(p.current)) cur = i;
        }
        View path = a.g.ladder(ORDER, states, cur, i -> a.pui.stepPage(ORDER[i]));
        ((LinearLayout.LayoutParams) path.getLayoutParams()).topMargin = u.dp(16);
        b.addView(path);

        Plan.Step now = p.step(p.current);
        if (now != null) {
            LinearLayout card = u.vcol();
            card.setBackground(u.pressable(u.tint, u.dp(16), 0));
            card.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(16));
            card.setClickable(true);
            card.setOnClickListener(v -> a.pui.stepPage(now.key));
            card.addView(u.tv("Do this now · step " + (cur + 1) + " of " + ORDER.length, 13, u.accent));
            card.addView(Ui.medium(u.tv(Gfx.stepEmoji(now.key) + "  " + Plan.TITLE.get(now.key), 18, u.text)));
            TextView act = u.tv(p.action(now, L), 15, u.text);
            act.setLineSpacing(0, 1.15f);
            act.setPadding(0, u.dp(4), 0, 0);
            card.addView(act);
            TextView why = u.tv(Plan.WHY.get(now.key), 14, u.muted);
            why.setLineSpacing(0, 1.15f);
            why.setPadding(0, u.dp(8), 0, 0);
            card.addView(why);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = u.dp(16);
            b.addView(card, lp);
        }

        b.addView(u.label("All six steps"));
        for (int i = 0; i < ORDER.length; i++) {
            Plan.Step s = p.step(ORDER[i]);
            if (s == null) continue;
            LinearLayout r = u.hrow();
            r.setGravity(Gravity.TOP);
            r.setPadding(0, u.dp(8), 0, u.dp(8));
            r.setBackground(u.ripple(android.graphics.Color.TRANSPARENT, u.dp(10)));
            final String key = s.key;
            r.setOnClickListener(v -> a.pui.stepPage(key));
            r.addView(a.g.avatar(Gfx.stepEmoji(s.key), null, 36));
            LinearLayout col = u.vcol();
            LinearLayout top = u.hrow();
            boolean quiet = "done".equals(s.status) || "skip".equals(s.status);
            top.addView(Ui.medium(u.tv(Plan.TITLE.get(s.key), 15, quiet ? u.muted : u.text)), Ui.weight(1));
            String state; int color;
            switch (s.status) {
                case "done": state = "✓ Done"; color = u.good; break;
                case "skip": state = "Not needed"; color = u.muted; break;
                default:
                    if (s.key.equals(p.current)) { state = "Now"; color = u.accent; }
                    else { state = i < cur ? "Then" : "Later"; color = u.muted; }
            }
            top.addView(u.tv(state, 13, color));
            col.addView(top);
            TextView act = u.tv(p.action(s, L), 13, u.muted);
            act.setLineSpacing(0, 1.1f);
            act.setPadding(0, u.dp(2), 0, 0);
            col.addView(act);
            r.addView(col, Ui.weight(1));
            r.setContentDescription((i + 1) + ". " + Plan.TITLE.get(s.key) + ", " + state + ". " + p.action(s, L));
            b.addView(r);
        }

        if (p.target.signum() > 0) {
            b.addView(u.label("This month"));
            String month = WealthUi.monthName(p.month);
            say(b, (p.left.signum() <= 0 ? "✓ You've set aside " + L.fmt(p.setAside) + " for " + month + "."
                    : (p.expected ? "When your income comes in, set aside " : "Set aside ") + L.fmt(p.left) + " first"
                    + (p.split.isEmpty() || p.split.get(0).to.isEmpty() ? "." : ", into " + p.split.get(0).to + ".")));
            if (p.safe.signum() > 0) {
                say(b, "Then " + L.fmt(p.safe) + " is safe to spend" + (p.perDay.signum() > 0
                        ? ", about " + L.fmt(p.perDay) + " a day for the " + p.daysLeft + " days left." : "."));
            }
        }
        TextView note = w.small(Plan.NOTE, u.muted, 20);
        note.setLineSpacing(0, 1.15f);
        b.addView(note);
        nextButton(b, "Go to Home").setOnClickListener(v -> {
            a.closeAllPages();
            a.selectTab(0);
        });
        skipLink(b, "You can change these answers any time in Plan → About you", () -> {
            a.closeAllPages();
            a.pui.aboutForm();
        });
    }
}
