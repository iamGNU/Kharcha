package app.fin.sms;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The money coach: what to do with your money next, by fixed rules (no AI, nothing online).
 * The same rules as fin_plan.py on the laptop; change both together.
 *
 * Ladder: starter emergency fund (1 month) → health insurance → term insurance (if someone depends
 * on you) → clear card debt → full emergency fund (6 months) → invest for goals, then freedom.
 * Each month: set aside first (20% unless you choose), split down the ladder; the rest is safe to spend,
 * after old dues (debts from before you started tracking), but never more than your bank, cash and wallets hold.
 */
final class Plan {
    static final String[] KEYS = {"income", "costs", "family", "dependents", "save", "months", "emergency", "work_health"};
    static final String DEFAULT_SAVE = "20%";
    static final BigDecimal HEALTH_ONE = new BigDecimal(1000000), HEALTH_FAMILY = new BigDecimal(2500000);
    static final int TERM_TIMES = 10, CARRIED_DAYS = 45;

    static final class Step {
        String key, status;     // status: done, open, ask (needs an answer), skip (not needed)
        BigDecimal target = BigDecimal.ZERO, have = BigDecimal.ZERO, gap = BigDecimal.ZERO;
    }

    /** One line of this month's "set aside first": an amount and the account it goes to. */
    static final class Part {
        String key, name, to;
        BigDecimal amount;
        boolean auto;
    }

    static final class Debt {
        String name;
        BigDecimal owed = BigDecimal.ZERO, carried = BigDecimal.ZERO;
    }

    BigDecimal income = BigDecimal.ZERO, costs = BigDecimal.ZERO, efHave = BigDecimal.ZERO;
    String incomeFrom = "none", costsFrom = "none", save = DEFAULT_SAVE, dependents = "", workHealth = "";
    int tracked, months = 6, family = 1;
    final List<String> emergency = new ArrayList<>();
    final List<Step> steps = new ArrayList<>();
    String current = "";
    final List<Debt> cards = new ArrayList<>(), loans = new ArrayList<>();
    final List<Wealth.Status> goals = new ArrayList<>();
    Wealth.Status corpus;
    // this month
    String month;
    BigDecimal got = BigDecimal.ZERO, target = BigDecimal.ZERO, setAside = BigDecimal.ZERO, left = BigDecimal.ZERO,
            spent = BigDecimal.ZERO, emiPaid = BigDecimal.ZERO, billsLeft = BigDecimal.ZERO, safe = BigDecimal.ZERO,
            perDay = BigDecimal.ZERO, oldPaid = BigDecimal.ZERO, available = BigDecimal.ZERO, shortBy = BigDecimal.ZERO;
    boolean expected;
    int daysLeft, streak;
    final List<Part> split = new ArrayList<>();

    Step step(String key) {
        for (Step s : steps) if (s.key.equals(key)) return s;
        return null;
    }

    static BigDecimal q(BigDecimal v) { return v.setScale(0, RoundingMode.HALF_UP); }

    static BigDecimal q(double v) { return q(BigDecimal.valueOf(v)); }

    /** Rounded up to the next step: targets read better as ₹16,000 than ₹15,712. */
    static BigDecimal up(BigDecimal v, long step) {
        if (v.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal s = BigDecimal.valueOf(step);
        return v.divide(s, 0, RoundingMode.CEILING).multiply(s);
    }

    private static BigDecimal or0(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    /** "20%" → {true, 20}; "10000" → {false, 10000}. */
    static Object[] parseSave(String s) {
        String t = (s == null || s.trim().isEmpty() ? DEFAULT_SAVE : s).trim().replace(",", "");
        if (t.endsWith("%")) return new Object[]{true, or0(Ledger.parse(t.substring(0, t.length() - 1)))};
        return new Object[]{false, or0(Ledger.parse(t))};
    }

    static BigDecimal saveTarget(String rule, BigDecimal income) {
        Object[] r = parseSave(rule);
        BigDecimal n = (BigDecimal) r[1];
        return (Boolean) r[0] ? q(income.multiply(n).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP)) : q(n);
    }

    // ------------------------------------------------------------ the maths

    static Plan of(Ledger l) { return of(l, LocalDate.now()); }

    static Plan of(Ledger l, LocalDate on) {
        Plan p = new Plan();
        Wealth w = l.w;
        Map<String, String> prof = w.plan;
        String iso = on.toString();
        Map<String, Ledger.Account> by = new HashMap<>();
        for (Ledger.Account a : l.accounts) by.put(a.name, a);

        // your numbers
        BigDecimal estIncome = incomeEstimate(l, on);
        BigDecimal pi = Ledger.parse(prof.get("income"));
        p.income = pi != null ? pi : estIncome;
        p.incomeFrom = pi != null ? "you" : p.income.signum() > 0 ? "ledger" : "none";
        String first = iso;
        for (Ledger.Tx t : l.txs) if (t.date.compareTo(first) < 0) first = t.date;
        p.tracked = (int) ChronoUnit.DAYS.between(Wealth.date(first), on) + 1;
        BigDecimal pc = Ledger.parse(prof.get("costs")), avg = w.avgMonthlyExpense();
        if (pc != null) {
            p.costs = q(pc);
            p.costsFrom = "you";
        } else if (p.tracked >= 28 && avg.signum() > 0) {
            p.costs = avg;
            p.costsFrom = "ledger";
        } else if (p.income.signum() > 0) {            // under a month of entries: assume you spend what you earn
            p.costs = q(p.income);
            p.costsFrom = "income";
        } else {                                        // spending so far, as if over at least a month
            LocalDate since = Wealth.date(first).isAfter(on.minusDays(89)) ? Wealth.date(first) : on.minusDays(89);
            BigDecimal sp = BigDecimal.ZERO;
            for (Ledger.Tx t : l.txs) {
                if ("expense".equals(t.type) && t.date.compareTo(since.toString()) >= 0 && t.date.compareTo(iso) <= 0) sp = sp.add(t.amount);
            }
            long days = Math.max(ChronoUnit.DAYS.between(since, on) + 1, 30);
            p.costs = q(sp.multiply(new BigDecimal("30.44")).divide(BigDecimal.valueOf(days), 10, RoundingMode.HALF_UP));
            p.costsFrom = p.costs.signum() > 0 ? "ledger" : "none";
        }
        p.months = Wealth.toInt(prof.get("months"), 6);
        p.family = Wealth.toInt(prof.get("family"), 1);
        p.dependents = prof.getOrDefault("dependents", "");
        p.workHealth = prof.getOrDefault("work_health", "");
        if (prof.containsKey("save")) p.save = prof.get("save");

        p.emergency.addAll(emergencyAccounts(prof, l));
        for (String n : p.emergency) if (by.containsKey(n)) p.efHave = p.efHave.add(by.get(n).value);
        Set<String> linked = new HashSet<>();
        for (Wealth.Status s : w.goalStatuses()) {
            if ("goal".equals(s.goal.kind)) {
                p.goals.add(s);
                linked.addAll(s.accounts);
            } else if ("corpus".equals(s.goal.kind)) {
                p.corpus = s;
            }
        }
        Set<String> dest = new HashSet<>(p.emergency);
        dest.addAll(linked);
        for (Ledger.Account a : l.accounts) {
            if (Wealth.INVEST.contains(a.cls()) || setAside(a.type)) dest.add(a.name);
        }

        // card debt carried past the bill, and loans
        String cutoff = on.minusDays(CARRIED_DAYS).toString();
        BigDecimal carriedTotal = BigDecimal.ZERO, loansOwed = BigDecimal.ZERO;
        for (Ledger.Account a : l.accounts) {
            String type = a.type.toLowerCase(Locale.ROOT);
            if ("card".equals(type)) {
                BigDecimal then = a.openingDate.compareTo(cutoff) <= 0 ? a.opening : BigDecimal.ZERO, paid = BigDecimal.ZERO;
                for (Ledger.Tx t : l.txs) {
                    BigDecimal d = delta(t, a.name);
                    if (d.signum() == 0) continue;
                    if (t.date.compareTo(cutoff) <= 0) then = then.add(d);
                    else if (t.date.compareTo(iso) <= 0 && d.signum() > 0) paid = paid.add(d);
                }
                Debt c = new Debt();
                c.name = a.name;
                c.owed = q(a.value.negate().max(BigDecimal.ZERO));
                c.carried = q(then.negate().subtract(paid).max(BigDecimal.ZERO));
                p.cards.add(c);
                carriedTotal = carriedTotal.add(c.carried);
            } else if ("loan".equals(type) && a.value.signum() < 0 && !a.closed) {
                Debt x = new Debt();
                x.name = a.name;
                x.owed = q(a.value.negate());
                p.loans.add(x);
                loansOwed = loansOwed.add(x.owed);
            }
        }
        Map<String, BigDecimal> cover = new HashMap<>();
        for (Wealth.Policy pol : w.policies) cover.merge(pol.type, pol.cover, BigDecimal::add);

        // the ladder
        BigDecimal starterT = up(p.costs, 1000);
        boolean noCosts = p.costs.signum() <= 0, hasEf = !p.emergency.isEmpty();
        p.add("starter", noCosts ? "ask" : hasEf && p.efHave.compareTo(starterT) >= 0 ? "done" : "open", starterT, p.efHave);
        BigDecimal healthT = p.family <= 1 ? HEALTH_ONE : HEALTH_FAMILY;
        BigDecimal healthHave = cover.getOrDefault("health", BigDecimal.ZERO);
        p.add("health", healthHave.compareTo(healthT) >= 0 ? "done" : "open", healthT, healthHave);
        BigDecimal termHave = cover.getOrDefault("term", BigDecimal.ZERO).add(cover.getOrDefault("life", BigDecimal.ZERO));
        if ("no".equals(p.dependents)) {
            p.add("term", "skip", BigDecimal.ZERO, termHave);
        } else {
            BigDecimal termT = up(p.income.multiply(BigDecimal.valueOf(12L * TERM_TIMES)).add(loansOwed), 500000);
            String st = !"yes".equals(p.dependents) || p.income.signum() <= 0 ? "ask" : termHave.compareTo(termT) >= 0 ? "done" : "open";
            p.add("term", st, termT, termHave);
        }
        p.add("debt", carriedTotal.signum() <= 0 ? "done" : "open", carriedTotal, BigDecimal.ZERO);
        BigDecimal fullT = up(p.costs.multiply(BigDecimal.valueOf(p.months)), 1000);
        p.add("full", noCosts ? "ask" : hasEf && p.efHave.compareTo(fullT) >= 0 ? "done" : "open", fullT, p.efHave);
        boolean behind = false;
        BigDecimal investNeed = BigDecimal.ZERO;
        List<Wealth.Status> all = new ArrayList<>(p.goals);
        if (p.corpus != null) all.add(p.corpus);
        for (Wealth.Status s : all) {
            if (s != p.corpus && "behind".equals(s.status)) behind = true;
            investNeed = investNeed.add(q(s.need).subtract(q(s.monthly)).max(BigDecimal.ZERO));
        }
        p.add("invest", p.corpus != null && !"behind".equals(p.corpus.status) && !behind ? "done" : "open",
                investNeed, BigDecimal.ZERO);
        for (Step s : p.steps) {
            if ("open".equals(s.status) || "ask".equals(s.status)) {
                p.current = s.key;
                break;
            }
        }

        // this month
        p.month = iso.substring(0, 7);
        LocalDate mLast = on.withDayOfMonth(on.lengthOfMonth());
        for (Ledger.Tx t : l.txs) {
            if (!t.date.startsWith(p.month)) continue;
            if ("income".equals(t.type)) p.got = p.got.add(t.amount);
            else if ("expense".equals(t.type)) p.spent = p.spent.add(t.amount);
            else if ("transfer".equals(t.type) && by.containsKey(t.to) && "loan".equals(by.get(t.to).type.toLowerCase(Locale.ROOT))) {
                p.emiPaid = p.emiPaid.add(t.amount);
            }
        }
        p.expected = p.got.signum() <= 0;
        BigDecimal base = p.expected ? p.income : p.got;
        p.target = saveTarget(p.save, base);
        Map<Ledger.Tx, BigDecimal> old = oldDues(l, by);
        for (Map.Entry<Ledger.Tx, BigDecimal> e : old.entrySet()) {
            if (e.getKey().date.startsWith(p.month)) p.oldPaid = p.oldPaid.add(e.getValue());
        }
        p.setAside = setAside(l, dest, p.month, old);
        BigDecimal auto = BigDecimal.ZERO;
        for (Wealth.Rec r : w.recs) {
            if (!Wealth.active(r)) continue;
            LocalDate nd = w.nextDue(r, on);
            if (nd == null || nd.isAfter(mLast)) continue;
            if ("transfer".equals(r.type) && dest.contains(r.to)) {
                p.part("auto", r.name, r.to, q(r.amount), true);
                auto = auto.add(r.amount);
            } else if ("expense".equals(r.type) || ("transfer".equals(r.type) && by.containsKey(r.to)
                    && "loan".equals(by.get(r.to).type.toLowerCase(Locale.ROOT)))) {
                p.billsLeft = p.billsLeft.add(r.amount);
            }
        }
        BigDecimal[] free = {p.target.subtract(p.setAside).subtract(auto).max(BigDecimal.ZERO)};
        String efTo = hasEf ? p.emergency.get(0) : "";
        BigDecimal given = p.give(free, "starter", "Starter emergency fund", efTo, noCosts ? BigDecimal.ZERO : starterT.subtract(p.efHave));
        for (Debt c : p.cards) p.give(free, "debt", "Pay off " + c.name, c.name, c.carried);
        p.give(free, "full", "Full emergency fund", efTo, noCosts ? BigDecimal.ZERO : fullT.subtract(p.efHave).subtract(given));
        List<Wealth.Status> byDate = new ArrayList<>(p.goals);
        byDate.sort((a, b) -> a.date.compareTo(b.date));
        for (Wealth.Status s : byDate) {
            if ("done".equals(s.status)) continue;
            p.give(free, "goal", s.goal.name, s.accounts.isEmpty() ? "" : s.accounts.get(0), q(s.need).subtract(q(s.monthly)));
        }
        String investTo = "";
        for (Ledger.Account a : l.accounts) {
            if (Wealth.INVEST.contains(a.cls()) && !linked.contains(a.name) && !p.emergency.contains(a.name)) {
                investTo = a.name;
                break;
            }
        }
        p.give(free, "freedom", p.corpus != null ? p.corpus.goal.name : "Investing", investTo, free[0]);

        p.left = p.target.subtract(p.setAside).max(BigDecimal.ZERO);
        BigDecimal byPlan = base.subtract(p.target.max(p.setAside)).subtract(p.spent).subtract(p.emiPaid)
                .subtract(p.billsLeft).subtract(p.oldPaid);
        // never more than is really there: bank, cash and wallets (not pots), less card dues, bills still due
        // and what's still to set aside; before income arrives, what you expect counts too
        BigDecimal have = p.expected ? base : BigDecimal.ZERO, cardDue = BigDecimal.ZERO;
        for (Ledger.Account a : l.accounts) {
            String type = a.type.toLowerCase(Locale.ROOT);
            if ("cash".equals(a.cls()) && !setAside(type) && !dest.contains(a.name)) have = have.add(a.value);
            if ("card".equals(type)) cardDue = cardDue.add(a.value.negate().max(BigDecimal.ZERO));
        }
        p.available = have.subtract(cardDue).subtract(p.billsLeft).subtract(p.left);
        p.safe = byPlan.min(p.available);
        p.shortBy = byPlan.signum() > 0 ? byPlan.subtract(p.safe.max(BigDecimal.ZERO)) : BigDecimal.ZERO;
        p.daysLeft = (int) ChronoUnit.DAYS.between(on, mLast) + 1;
        p.perDay = p.safe.signum() > 0 ? p.safe.divide(BigDecimal.valueOf(p.daysLeft), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO;

        // months in a row you set aside the full amount
        LocalDate mFirst = on.withDayOfMonth(1);
        for (int k = 0; k <= 24; k++) {
            String mk = mFirst.minusMonths(k).toString().substring(0, 7);
            if (mk.compareTo(first.substring(0, 7)) < 0) break;
            BigDecimal inc = BigDecimal.ZERO;
            for (Ledger.Tx t : l.txs) if ("income".equals(t.type) && t.date.startsWith(mk)) inc = inc.add(t.amount);
            boolean ok = inc.signum() > 0 && setAside(l, dest, mk, old).compareTo(saveTarget(p.save, inc)) >= 0;
            if (ok) p.streak++;
            else if (k > 0 && inc.signum() > 0) break;
        }
        return p;
    }

    private void add(String key, String status, BigDecimal target, BigDecimal have) {
        Step s = new Step();
        s.key = key;
        s.status = status;
        s.target = q(target);
        s.have = q(have);
        s.gap = q(target.subtract(have).max(BigDecimal.ZERO));
        steps.add(s);
    }

    private void part(String key, String name, String to, BigDecimal amount, boolean auto) {
        Part x = new Part();
        x.key = key;
        x.name = name;
        x.to = to;
        x.amount = amount;
        x.auto = auto;
        split.add(x);
    }

    private BigDecimal give(BigDecimal[] free, String key, String name, String to, BigDecimal want) {
        BigDecimal amt = q(free[0].min(want.max(BigDecimal.ZERO)));
        if (amt.signum() > 0) {
            part(key, name, to, amt, false);
            free[0] = free[0].subtract(amt);
        }
        return amt;
    }

    private static BigDecimal delta(Ledger.Tx t, String acc) {
        BigDecimal d = BigDecimal.ZERO;
        if ("expense".equals(t.type) && t.account.equals(acc)) d = d.subtract(t.amount);
        if ("income".equals(t.type) && t.account.equals(acc)) d = d.add(t.amount);
        if ("transfer".equals(t.type)) {
            if (t.account.equals(acc)) d = d.subtract(t.amount);
            if (t.to.equals(acc)) d = d.add(t.amount);
        }
        return d;
    }

    /** Average income of the last 3 calendar months (this one included) that had any. */
    static BigDecimal incomeEstimate(Ledger l, LocalDate on) {
        BigDecimal sum = BigDecimal.ZERO;
        int n = 0;
        String iso = on.toString();
        for (int k = 0; k < 3; k++) {
            String m = on.withDayOfMonth(1).minusMonths(k).toString().substring(0, 7);
            BigDecimal s = BigDecimal.ZERO;
            for (Ledger.Tx t : l.txs) {
                if ("income".equals(t.type) && t.date.startsWith(m) && t.date.compareTo(iso) <= 0) s = s.add(t.amount);
            }
            if (s.signum() > 0) {
                sum = sum.add(s);
                n++;
            }
        }
        return n == 0 ? BigDecimal.ZERO : q(sum.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_UP));
    }

    static List<String> emergencyAccounts(Map<String, String> prof, Ledger l) {
        List<String> out = new ArrayList<>();
        String chosen = prof.getOrDefault("emergency", "");
        for (String n : chosen.split(";")) if (!n.trim().isEmpty() && l.account(n.trim()) != null) out.add(l.account(n.trim()).name);
        if (!out.isEmpty()) return out;
        for (Wealth.Goal g : l.w.goals) {
            if (!"emergency".equals(g.kind)) continue;
            for (String n : g.linked()) if (l.account(n) != null) out.add(l.account(n).name);
            if (!out.isEmpty()) return out;
        }
        for (Ledger.Account a : l.accounts) if (a.name.toLowerCase(Locale.ROOT).contains("emergency")) out.add(a.name);
        return out;
    }

    /** Cash-like accounts that are set aside, not spending money: a savings account, or a pot kept inside the bank.
     *  Same as fin_plan.DEST_TYPES. */
    static boolean setAside(String type) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        return "savings".equals(t) || "pot".equals(t);
    }

    /**
     * Money moved into savings and investments in a month, less what came back out. Paying off an old
     * negative balance (see oldDues) isn't saving, so it doesn't count.
     */
    static BigDecimal setAside(Ledger l, Set<String> dest, String month, Map<Ledger.Tx, BigDecimal> old) {
        BigDecimal total = BigDecimal.ZERO;
        for (Ledger.Tx t : l.txs) {
            if (!"transfer".equals(t.type) || !t.date.startsWith(month)) continue;
            boolean into = dest.contains(t.to), out = dest.contains(t.account);
            if (into && !out) total = total.add(t.amount).subtract(old.getOrDefault(t, BigDecimal.ZERO));
            else if (out && !into) total = total.subtract(t.amount);
        }
        return total.max(BigDecimal.ZERO);
    }

    /**
     * For each transfer, how much of it paid off a debt from before you started tracking: an account added
     * with a balance below zero, like a card bill or a negative broker balance. Payments clear that old debt
     * first. Loans are left out: their EMIs are counted already. The same as fin_plan.old_dues.
     */
    static Map<Ledger.Tx, BigDecimal> oldDues(Ledger l, Map<String, Ledger.Account> by) {
        Map<Ledger.Tx, BigDecimal> out = new java.util.IdentityHashMap<>();
        for (Ledger.Account a : l.accounts) {
            BigDecimal owed = a.opening.negate();
            if ("loan".equals(a.type.toLowerCase(Locale.ROOT)) || owed.signum() <= 0) continue;
            List<Ledger.Tx> pays = new ArrayList<>();
            for (Ledger.Tx t : l.txs) {
                if ("transfer".equals(t.type) && a.name.equals(t.to) && !a.name.equals(t.account)) pays.add(t);
            }
            pays.sort((x, y) -> x.date.compareTo(y.date));          // stable: entry order within a day
            for (Ledger.Tx t : pays) {
                if (owed.signum() <= 0) break;
                BigDecimal amt = t.amount.min(owed);
                out.merge(t, amt, BigDecimal::add);
                owed = owed.subtract(amt);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ words

    static final Map<String, String> TITLE = new HashMap<>(), WHY = new HashMap<>(), SHORT = new HashMap<>();
    static final Map<String, String[]> TIPS = new HashMap<>();
    static final String NOTE = "General guidance from common rules of thumb, not advice on any particular product.";

    static {
        TITLE.put("starter", "Starter emergency fund");
        TITLE.put("health", "Health insurance");
        TITLE.put("term", "Term insurance");
        TITLE.put("debt", "Clear card debt");
        TITLE.put("full", "Full emergency fund");
        TITLE.put("invest", "Invest for your goals");
        SHORT.put("starter", "1 month of costs");
        SHORT.put("health", "Your own cover");
        SHORT.put("term", "If someone depends on you");
        SHORT.put("debt", "Cards charge 30–48% a year");
        SHORT.put("full", "Months of costs, untouched");
        SHORT.put("invest", "Goals, then freedom");
        WHY.put("starter", "A month of costs set aside means a broken phone or a hospital visit doesn't become card debt. "
                + "It's the first thing to build, before anything else.");
        WHY.put("health", "One hospital stay can wipe out years of saving. Buy your own policy even if work covers you: "
                + "that cover ends when the job does.");
        WHY.put("term", "If someone lives on your income, a plain term plan replaces it if you die. It's cheap when you're young.");
        WHY.put("debt", "Credit cards charge 30–48% a year on a carried balance. No investment reliably beats that, so "
                + "paying it off is the best return you can get.");
        WHY.put("full", "Six months of costs covers losing a job or a long illness without selling investments at a bad time.");
        WHY.put("invest", "With the base in place, your money can grow. Each goal gets its monthly amount, nearest date first, "
                + "and the rest goes towards financial freedom.");
        TIPS.put("starter", new String[]{
                "Keep it where you can reach it the same day: a savings account or a sweep-in FD.",
                "Never in shares or equity funds: they can be down exactly when you need the money.",
                "Use it only for real emergencies, and fill it back up after."});
        TIPS.put("health", new String[]{
                "Cover from work is a bonus, not a plan: it stops if you change or lose the job.",
                "Look for no room-rent cap and a short waiting period for existing illnesses.",
                "A super top-up is a cheap way to raise cover on top of a base policy.",
                "Buy it young and healthy: premiums are lower and waiting periods start sooner."});
        TIPS.put("term", new String[]{
                "Pick a plain term plan: it pays only if you die, which is why it's cheap.",
                "Don't mix insurance and investing: endowment, money-back and ULIP plans give less cover and low returns.",
                "Cover until your family wouldn't need your income, usually age 60–65.",
                "Not needed yet if nobody depends on your income."});
        TIPS.put("debt", new String[]{
                "Always pay the full card bill by the due date, never just the minimum.",
                "If you can't, a personal loan at a lower rate can replace card debt.",
                "Loans above about 10% (personal, car) are worth prepaying before you invest more than your SIPs. "
                        + "Home and education loans are cheaper: keep paying the EMI."});
        TIPS.put("full", new String[]{
                "Keep a month in your savings account and the rest in a sweep-in FD or a liquid fund.",
                "6 months suits a steady salary; choose more if your income is irregular or one person earns for the family.",
                "Once it's full, what you were putting in moves on to your goals."});
        TIPS.put("invest", new String[]{
                "Under 3 years away: keep it safe (FD, RD). 3–7 years: a mix. 7+ years: equity index funds suit.",
                "Automate it with a SIP on the day after your salary arrives.",
                "Raise your SIPs by about 10% each year as your income grows.",
                "Don't stop SIPs when markets fall: you buy more for the same money."});
    }

    /** What to do for a step, in one line. */
    String action(Step s, Ledger l) {
        String ef = emergency.isEmpty() ? "an account just for emergencies" : String.join(" / ", emergency);
        switch (s.status) {
            case "done":
                switch (s.key) {
                    case "starter": return "Done. Keep it for emergencies only.";
                    case "health": return "Done: " + l.cmp(s.have) + " of cover. Review it every 2–3 years.";
                    case "term": return "Done: " + l.cmp(s.have) + " of cover.";
                    case "debt": return "No card debt carried. Keep paying the full bill each month.";
                    case "full": return "Done: " + months + " months of costs set aside.";
                    default: return "On track. Raise your SIPs by about 10% a year.";
                }
            case "skip":
                return "Not needed while nobody depends on your income.";
            default:
        }
        switch (s.key) {
            case "starter":
                if ("ask".equals(s.status)) return "Add your spending for a few weeks, or tell Kharcha what a month costs you.";
                return "Move " + l.cmp(s.gap) + " more into " + ef + ".";
            case "health":
                if (s.have.signum() > 0) return "Top up your cover by " + l.cmp(s.gap) + ".";
                return "Buy your own health cover of " + l.cmp(s.target) + (family <= 1 ? " for you." : " for your family of " + family + ".");
            case "term":
                if ("ask".equals(s.status)) {
                    return "yes".equals(dependents) ? "Tell Kharcha your monthly income to size it."
                            : "Does anyone depend on your income? Answer in About you.";
                }
                return "Get a term plan of about " + l.cmp(s.target) + " (10× a year's income, plus loans).";
            case "debt":
                return "Pay " + l.cmp(s.target) + " of carried card balance.";
            case "full":
                if ("ask".equals(s.status)) return "Add your spending for a few weeks, or tell Kharcha what a month costs you.";
                return "Grow " + ef + " by " + l.cmp(s.gap) + " to " + months + " months of costs.";
            default:
                return s.target.signum() > 0 ? "Put " + l.cmp(s.target) + " a month towards your goals."
                        : "Set your financial freedom goal so Kharcha can size your SIPs.";
        }
    }

    // ------------------------------------------------------------ for checking against fin_plan.py

    JSONObject toJson() {
        JSONArray st = new JSONArray(), sp = new JSONArray(), cs = new JSONArray(), ls = new JSONArray();
        for (Step s : steps) {
            st.put(Store.json("key", s.key, "status", s.status, "target", s.target.toPlainString(),
                    "have", s.have.toPlainString(), "gap", s.gap.toPlainString()));
        }
        for (Part x : split) {
            sp.put(Store.json("key", x.key, "name", x.name, "to", x.to, "amount", x.amount.toPlainString(), "auto", x.auto));
        }
        for (Debt c : cards) cs.put(Store.json("name", c.name, "owed", c.owed.toPlainString(), "carried", c.carried.toPlainString()));
        for (Debt c : loans) ls.put(Store.json("name", c.name, "owed", c.owed.toPlainString()));
        JSONObject m = Store.json("month", month, "income", q(got).toPlainString(), "expected", expected,
                "target", target.toPlainString(), "set_aside", q(setAside).toPlainString(), "left", q(left).toPlainString(),
                "split", sp, "spent", q(spent).toPlainString(), "emi_paid", q(emiPaid).toPlainString(),
                "bills_left", q(billsLeft).toPlainString(), "old_paid", q(oldPaid).toPlainString(),
                "available", q(available).toPlainString(), "short", q(shortBy).toPlainString(), "safe", q(safe).toPlainString(),
                "per_day", perDay.toPlainString(), "days_left", daysLeft);
        return Store.json("income", q(income).toPlainString(), "income_from", incomeFrom, "costs", q(costs).toPlainString(),
                "costs_from", costsFrom, "tracked_days", tracked, "save", save, "months", months, "family", family,
                "dependents", dependents, "emergency", new JSONArray(emergency), "emergency_have", q(efHave).toPlainString(),
                "steps", st, "current", current, "cards", cs, "loans", ls, "month", m, "streak", streak);
    }
}
