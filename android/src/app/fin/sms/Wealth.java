package app.fin.sms;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Investments, FDs, SIPs/premiums/EMIs, insurance and goals. The same sums as fin_wealth.py,
 * so the app shows the right numbers away from home too, including changes not yet synced.
 */
final class Wealth {
    static final Map<String, String> CLASS = new HashMap<>();
    static final Map<String, String> CLASS_LABEL = new LinkedHashMap<>();
    static final Map<String, Integer> EVERY = new LinkedHashMap<>();
    static final Map<String, Integer> COMPOUND = new HashMap<>();
    static final Set<String> INVEST = new HashSet<>(java.util.Arrays.asList("equity", "debt", "gold"));

    static {
        String[][] c = {{"cash", "cash"}, {"bank", "cash"}, {"wallet", "cash"}, {"savings", "cash"}, {"pot", "cash"},
                {"fd", "debt"}, {"rd", "debt"}, {"ppf", "debt"}, {"epf", "debt"}, {"bonds", "debt"},
                {"mf", "equity"}, {"stocks", "equity"}, {"investment", "equity"}, {"nps", "equity"},
                {"gold", "gold"}, {"receivable", "owed"}, {"card", "owe"}, {"loan", "owe"}};
        for (String[] x : c) CLASS.put(x[0], x[1]);
        CLASS_LABEL.put("cash", "Cash & bank");
        CLASS_LABEL.put("equity", "Equity");
        CLASS_LABEL.put("debt", "Debt");
        CLASS_LABEL.put("gold", "Gold");
        CLASS_LABEL.put("owed", "Owed to you");
        CLASS_LABEL.put("owe", "You owe");
        EVERY.put("monthly", 1);
        EVERY.put("quarterly", 3);
        EVERY.put("half-yearly", 6);
        EVERY.put("yearly", 12);
        COMPOUND.put("monthly", 12);
        COMPOUND.put("quarterly", 4);
        COMPOUND.put("half-yearly", 2);
        COMPOUND.put("yearly", 1);
    }

    /** A SIP, RD instalment, premium, EMI, bill, subscription or salary. */
    static final class Rec {
        String id = "", name = "", kind = "", type = "expense", account = "", to = "", category = "",
                every = "monthly", start = "", end = "", lastPaid = "", policy = "", opId;
        int day = 1;
        BigDecimal amount = BigDecimal.ZERO;
        boolean pending() { return opId != null; }
    }

    static final class Fd {
        String account = "", start = "", maturity = "", compounding = "quarterly", payout = "cumulative", status = "open";
        BigDecimal principal = BigDecimal.ZERO, rate = BigDecimal.ZERO;
        boolean open() { return !"closed".equals(status); }
    }

    static final class Policy {
        String id = "", name = "", type = "health", insurer = "", number = "", every = "yearly", renews = "",
                members = "", notes = "", opId;
        BigDecimal cover = BigDecimal.ZERO, premium = BigDecimal.ZERO;
        boolean pending() { return opId != null; }
        String key() { return pending() ? "op:" + opId : id; }
    }

    static final class Goal {
        String id = "", name = "", kind = "goal", date = "", inflation = "", ret = "", accounts = "", notes = "", opId;
        BigDecimal target = BigDecimal.ZERO;
        Map<String, String> params = new LinkedHashMap<>();
        boolean pending() { return opId != null; }
        List<String> linked() {
            List<String> out = new ArrayList<>();
            for (String s : accounts.split(";")) if (!s.trim().isEmpty()) out.add(s.trim());
            return out;
        }
    }

    static final class Snap {
        String date = "", account = "";
        BigDecimal value = BigDecimal.ZERO;
    }

    /** Something coming up: an instalment, an FD maturing, a policy renewing. */
    static final class Due {
        String kind = "", name = "", date = "";
        BigDecimal amount = BigDecimal.ZERO;
        boolean overdue;
        Rec rec;
        Fd fd;
        Policy policy;
    }

    static final class Status {
        Goal goal;
        String date = "", status = "behind", eta = "";
        int months, age, retire, life;
        double target, have, monthly, need, projected, progress, monthlyExpense, expenseAtFreedom, targetToday;
        /** Financial freedom: true when you typed your own target instead of letting it be worked out. */
        boolean customTarget;
        List<String> accounts = new ArrayList<>();
    }

    static final class Point {
        String month;
        BigDecimal value;
    }

    private final Ledger l;
    final List<Rec> recs = new ArrayList<>();
    final List<Fd> fds = new ArrayList<>();
    final List<Policy> policies = new ArrayList<>();
    final List<Goal> goals = new ArrayList<>();
    final List<Snap> snaps = new ArrayList<>();
    final List<Point> history = new ArrayList<>();
    /** Your answers for the money plan (plan.csv): income, costs, family… see Plan.KEYS. */
    final Map<String, String> plan = new LinkedHashMap<>();

    Wealth(Ledger l) { this.l = l; }

    // ------------------------------------------------------------ reading the laptop's copy

    void read(JSONObject w) {
        JSONArray a = w.optJSONArray("recurring");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Rec r = new Rec();
            r.id = o.optString("id");
            r.name = o.optString("name");
            r.kind = o.optString("kind");
            r.type = o.optString("type", "expense");
            r.amount = orZero(Ledger.parse(o.optString("amount")));
            r.account = o.optString("account");
            r.to = o.optString("to");
            r.category = o.optString("category");
            r.every = o.optString("every", "monthly");
            r.day = toInt(o.optString("day"), 1);
            r.start = o.optString("start");
            r.end = o.optString("end");
            r.lastPaid = o.optString("last_paid");
            r.policy = o.optString("policy");
            recs.add(r);
        }
        a = w.optJSONArray("fds");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Fd f = new Fd();
            f.account = o.optString("account");
            f.principal = orZero(Ledger.parse(o.optString("principal")));
            f.rate = orZero(Ledger.parse(o.optString("rate")));
            f.start = o.optString("start");
            f.maturity = o.optString("maturity");
            f.compounding = o.optString("compounding", "quarterly");
            f.payout = o.optString("payout", "cumulative");
            f.status = o.optString("status", "open");
            fds.add(f);
        }
        a = w.optJSONArray("policies");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Policy p = new Policy();
            p.id = o.optString("id");
            p.name = o.optString("name");
            p.type = o.optString("type", "health");
            p.insurer = o.optString("insurer");
            p.number = o.optString("number");
            p.cover = orZero(Ledger.parse(o.optString("cover")));
            p.premium = orZero(Ledger.parse(o.optString("premium")));
            p.every = o.optString("every", "yearly");
            p.renews = o.optString("renews");
            p.members = o.optString("members");
            p.notes = o.optString("notes");
            policies.add(p);
        }
        a = w.optJSONArray("goal_rows");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Goal g = new Goal();
            g.id = o.optString("id");
            g.name = o.optString("name");
            g.kind = o.optString("kind", "goal");
            g.target = orZero(Ledger.parse(o.optString("target")));
            g.date = o.optString("date");
            g.inflation = o.optString("inflation");
            g.ret = o.optString("return");
            g.accounts = o.optString("accounts");
            g.params = parseParams(o.optString("params"));
            g.notes = o.optString("notes");
            goals.add(g);
        }
        a = w.optJSONArray("values");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Snap s = new Snap();
            s.date = o.optString("date");
            s.account = o.optString("account");
            s.value = orZero(Ledger.parse(o.optString("value")));
            snaps.add(s);
        }
        a = w.optJSONArray("plan");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optString("value").trim().isEmpty()) plan.put(o.optString("key"), o.optString("value").trim());
        }
        a = w.optJSONArray("history");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Point p = new Point();
            p.month = o.optString("month");
            p.value = orZero(Ledger.parse(o.optString("value")));
            history.add(p);
        }
    }

    // ------------------------------------------------------------ changes made on the phone

    /** Applies a change not yet on the laptop. Returns false for kinds this class doesn't own. */
    boolean apply(String kind, JSONObject f, String opId) {
        switch (kind) {
            case "value": {
                String acc = l.matchAccount(f.optString("account"));
                BigDecimal v = Ledger.parse(f.optString("value"));
                String d = orToday(f.optString("date"));
                if (v == null) return true;
                snaps.removeIf(s -> s.account.equals(acc) && s.date.equals(d));
                Snap s = new Snap();
                s.account = acc;
                s.date = d;
                s.value = v;
                snaps.add(s);
                return true;
            }
            case "account_type": {
                Ledger.Account a = l.account(f.optString("name"));
                if (a != null) a.type = f.optString("type").toLowerCase(java.util.Locale.ROOT);
                return true;
            }
            case "recur_save":
                saveRec(f, opId);
                return true;
            case "recur_paid": {
                Rec r = rec(f.optString("id"));
                if (r == null) return true;
                LocalDate due = nextDue(r, LocalDate.now());
                if (due == null) return true;
                if (!f.optBoolean("skip")) {
                    String when = f.optString("date");
                    if (when.isEmpty()) when = (due.isAfter(LocalDate.now()) ? LocalDate.now() : due).toString();
                    String amount = f.optString("amount");
                    l.addPending(Store.json("type", r.type, "amount", amount.isEmpty() ? Ledger.plain(r.amount) : amount,
                            "category", r.category, "description", r.name, "account", r.account, "to", r.to,
                            "date", when), opId);
                }
                r.lastPaid = due.toString();
                if (!r.policy.isEmpty()) {
                    for (Policy p : policies) {
                        if (p.key().equals(r.policy) && !p.renews.isEmpty()) {
                            LocalDate rd = date(p.renews);
                            p.renews = addMonths(rd, EVERY.getOrDefault(p.every, 12), rd.getDayOfMonth()).toString();
                        }
                    }
                }
                return true;
            }
            case "recur_remove": {
                String id = f.optString("id");
                recs.removeIf(r -> !r.pending() && r.id.equals(id));
                return true;
            }
            case "fd_save":
                saveFd(f, opId);
                return true;
            case "fd_close":
                closeFd(f, opId);
                return true;
            case "policy_save":
                savePolicy(f, opId);
                return true;
            case "policy_remove": {
                String id = f.optString("id");
                policies.removeIf(p -> !p.pending() && p.id.equals(id));
                recs.removeIf(r -> r.policy.equals(id));
                return true;
            }
            case "goal_save":
                saveGoal(f, opId);
                return true;
            case "goal_remove": {
                String id = f.optString("id");
                goals.removeIf(g -> !g.pending() && g.id.equals(id));
                return true;
            }
            case "plan_save":
                for (String k : Plan.KEYS) {
                    if (!f.has(k)) continue;
                    String v = f.optString(k).trim();
                    if (v.isEmpty()) plan.remove(k);
                    else plan.put(k, v);
                }
                return true;
            default:
                return false;
        }
    }

    private void saveRec(JSONObject f, String opId) {
        Rec old = f.optString("id").isEmpty() ? null : rec(f.optString("id"));
        Rec r = old != null ? old : new Rec();
        if (old == null) r.opId = opId;
        r.name = f.optString("name").trim();
        r.amount = orZero(Ledger.parse(f.optString("amount")));
        r.every = EVERY.containsKey(f.optString("every")) ? f.optString("every") : "monthly";
        r.account = l.matchAccount(f.optString("account"));
        String to = f.optString("to").trim();
        r.type = f.optString("type");
        if (r.type.isEmpty()) r.type = to.isEmpty() ? "expense" : "transfer";
        if ("transfer".equals(r.type)) {
            r.to = l.matchAccount(to);
            r.category = "";
        } else {
            r.to = "";
            r.category = l.matchCategory(f.optString("category"));
        }
        String k = f.optString("kind");
        r.kind = !k.isEmpty() ? k : !r.kind.isEmpty() ? r.kind : "transfer".equals(r.type) ? "sip" : "bill";
        if (old == null || !f.optString("start").isEmpty()) r.start = orToday(f.optString("start"));
        r.day = toInt(f.optString("day"), date(r.start).getDayOfMonth());
        String end = f.optString("end");
        r.end = end.length() == 7 ? date(end + "-01").withDayOfMonth(date(end + "-01").lengthOfMonth()).toString() : end;
        if (!f.optString("policy").isEmpty()) r.policy = f.optString("policy");
        if (old == null) {
            LocalDate last = null, today = LocalDate.now();
            while (true) {
                LocalDate d = scheduleAfter(r, last);
                if (d == null || !d.isBefore(today)) break;
                last = d;
            }
            r.lastPaid = last == null ? "" : last.toString();
            recs.add(r);
        }
    }

    private void saveFd(JSONObject f, String opId) {
        String name = f.optString("name").trim();
        BigDecimal principal = orZero(Ledger.parse(f.optString("principal")));
        String start = orToday(f.optString("start"));
        String src = f.optString("source").trim();
        Ledger.Account acc = l.account(name);
        if (acc == null) {
            acc = new Ledger.Account();
            acc.name = name;
            acc.type = f.optString("kind").isEmpty() ? "fd" : f.optString("kind");
            acc.opening = src.isEmpty() ? principal : BigDecimal.ZERO;
            acc.openingDate = start;
            l.accounts.add(acc);
            if (!src.isEmpty()) {
                l.addPending(Store.json("type", "transfer", "amount", Ledger.plain(principal), "account", src,
                        "to", name, "description", "Opened " + name, "date", start), opId);
            }
        }
        Fd fd = fd(acc.name);
        if (fd == null) {
            fd = new Fd();
            fds.add(fd);
        }
        fd.account = acc.name;
        fd.principal = principal;
        fd.rate = orZero(Ledger.parse(f.optString("rate")));
        fd.start = start;
        String m = f.optString("maturity");
        fd.maturity = m.length() == 7 ? date(m + "-01").withDayOfMonth(date(m + "-01").lengthOfMonth()).toString() : m;
        fd.compounding = f.optString("compounding").isEmpty() ? "quarterly" : f.optString("compounding");
        fd.payout = f.optString("payout").isEmpty() ? "cumulative" : f.optString("payout");
        fd.status = "open";
    }

    private void closeFd(JSONObject f, String opId) {
        String name = l.matchAccount(f.optString("name"));
        Fd fd = fd(name);
        if (fd == null || !fd.open()) return;
        String on = orToday(f.optString("date"));
        BigDecimal have = bookOn(name, on);
        BigDecimal worth = Ledger.parse(f.optString("amount"));
        if (worth == null) worth = have.add(fdValue(fd, date(on))).subtract(fd.principal);
        BigDecimal interest = worth.subtract(have).setScale(2, RoundingMode.HALF_UP);
        if (interest.signum() > 0) {
            l.addPending(Store.json("type", "income", "amount", Ledger.plain(interest), "category", "Interest",
                    "description", name + " interest", "account", name, "date", on), opId);
        }
        l.addPending(Store.json("type", "transfer", "amount", Ledger.plain(worth), "account", name,
                "to", l.matchAccount(f.optString("to")), "description", name + " closed", "date", on), opId);
        fd.status = "closed";
    }

    private void savePolicy(JSONObject f, String opId) {
        Policy old = f.optString("id").isEmpty() ? null : policy(f.optString("id"));
        Policy p = old != null ? old : new Policy();
        if (old == null) {
            p.opId = opId;
            policies.add(p);
        }
        p.name = f.optString("name").trim();
        p.type = f.optString("type").isEmpty() ? "health" : f.optString("type");
        p.insurer = f.optString("insurer");
        p.number = f.optString("number");
        p.cover = orZero(Ledger.parse(f.optString("cover")));
        p.premium = orZero(Ledger.parse(f.optString("premium")));
        p.every = EVERY.containsKey(f.optString("every")) ? f.optString("every") : "yearly";
        p.renews = f.optString("renews");
        p.members = f.optString("members");
        p.notes = f.optString("notes");
        String from = f.optString("account");
        if (p.premium.signum() > 0 && !p.renews.isEmpty() && !from.isEmpty()) {
            Rec linked = null;
            for (Rec r : recs) if (r.policy.equals(p.key())) linked = r;
            saveRec(Store.json("id", linked == null || linked.pending() ? "" : linked.id, "name", p.name + " premium",
                    "amount", Ledger.plain(p.premium), "every", p.every, "account", from, "type", "expense",
                    "category", "Insurance", "kind", "premium", "start", p.renews, "policy", p.key()), opId);
            if (linked != null && linked.pending()) recs.remove(linked);
        }
    }

    private void saveGoal(JSONObject f, String opId) {
        String kind = f.optString("kind").isEmpty() ? "goal" : f.optString("kind");
        Goal old = f.optString("id").isEmpty() ? null : goal(f.optString("id"));
        if (old == null && "corpus".equals(kind)) old = corpus();
        Goal g = old != null ? old : new Goal();
        if (old == null) {
            g.opId = opId;
            g.kind = kind;
            g.inflation = "corpus".equals(kind) ? "6" : "emergency".equals(kind) ? "0" : "6";
            g.ret = "corpus".equals(kind) ? "11" : "emergency".equals(kind) ? "6.5" : "7";
            goals.add(g);
        }
        String name = f.optString("name").trim();
        if (!name.isEmpty()) g.name = name;
        else if (g.name.isEmpty()) g.name = "corpus".equals(g.kind) ? "Financial freedom" : "Goal";
        if (!"corpus".equals(g.kind)) {
            g.target = orZero(Ledger.parse(f.optString("target")));
            String d = f.optString("date");
            g.date = d.length() == 7 ? date(d + "-01").withDayOfMonth(date(d + "-01").lengthOfMonth()).toString() : d;
        } else {
            if (f.optBoolean("replace")) for (String k : new String[]{"expense", "target", "life", "post"}) g.params.remove(k);
            BigDecimal t = Ledger.parse(f.optString("target"));
            if (t != null && t.signum() > 0) g.params.put("target", Ledger.plain(t));
        }
        for (String k : new String[]{"age", "retire", "life", "expense", "post"}) {
            String v = f.optString(k).trim();
            if (!v.isEmpty()) g.params.put(k, v);
        }
        if (!f.optString("inflation").isEmpty()) g.inflation = f.optString("inflation");
        if (!f.optString("ret").isEmpty()) g.ret = f.optString("ret");
        if (f.has("accounts")) {
            List<String> names = new ArrayList<>();
            for (String s : f.optString("accounts").split(";")) if (!s.trim().isEmpty()) names.add(l.matchAccount(s));
            g.accounts = String.join(";", names);
        }
    }

    // ------------------------------------------------------------ lookups

    Rec rec(String id) {
        for (Rec r : recs) if (!r.pending() && r.id.equals(id)) return r;
        return null;
    }

    Fd fd(String account) {
        for (Fd f : fds) if (f.account.equalsIgnoreCase(account)) return f;
        return null;
    }

    Policy policy(String id) {
        for (Policy p : policies) if (!p.pending() && p.id.equals(id)) return p;
        return null;
    }

    Goal goal(String id) {
        for (Goal g : goals) if (!g.pending() && g.id.equals(id)) return g;
        return null;
    }

    Goal corpus() {
        for (Goal g : goals) if ("corpus".equals(g.kind)) return g;
        return null;
    }

    static String classOf(String type) {
        String c = CLASS.get(type == null ? "" : type.toLowerCase(java.util.Locale.ROOT));
        return c == null ? "cash" : c;
    }

    // ------------------------------------------------------------ values

    /** Called once balances are known: what each account is worth today. */
    void finish() {
        String today = LocalDate.now().toString();
        for (Ledger.Account a : l.accounts) {
            a.invested = a.balance;
            a.value = a.balance;
            a.valuedOn = "";
            Fd fd = fd(a.name);
            if (fd != null && fd.open()) {
                if (fd.start.compareTo(today) <= 0) {
                    a.value = a.balance.add(fdValue(fd, LocalDate.now())).subtract(fd.principal);
                }
                continue;
            }
            Snap last = null;
            for (Snap s : snaps) {
                if (s.account.equals(a.name) && s.date.compareTo(today) <= 0 && (last == null || s.date.compareTo(last.date) >= 0)) {
                    last = s;
                }
            }
            if (last != null) {
                BigDecimal later = BigDecimal.ZERO;
                for (Ledger.Tx t : l.txs) {
                    if (t.date.compareTo(last.date) > 0 && t.date.compareTo(today) <= 0) later = later.add(delta(t, a.name));
                }
                a.value = last.value.add(later);
                a.valuedOn = last.date;
            }
        }
        Collections.sort(recs, (x, y) -> x.name.compareToIgnoreCase(y.name));
        history.clear();
        history.addAll(monthEnds(LocalDate.now()));
    }

    /** Net worth at each of the last 12 month-ends (this month: today), as fin_wealth.report does it. */
    List<Point> monthEnds(LocalDate on) {
        List<Point> out = new ArrayList<>();
        String first = null;
        for (Ledger.Tx t : l.txs) if (first == null || t.date.compareTo(first) < 0) first = t.date;
        for (int k = 11; k >= 0; k--) {
            LocalDate m = on.withDayOfMonth(1).minusMonths(k);
            LocalDate end = m.withDayOfMonth(m.lengthOfMonth());
            if (end.isAfter(on)) end = on;
            String e = end.toString();
            if (first != null && e.compareTo(first) < 0) continue;
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal v : valuesOn(e).values()) sum = sum.add(v);
            Point p = new Point();
            p.month = m.toString().substring(0, 7);
            p.value = sum.setScale(0, RoundingMode.HALF_UP);
            out.add(p);
        }
        return out;
    }

    /** What each account was worth at the end of day `on` (fin_wealth.values). */
    Map<String, BigDecimal> valuesOn(String on) {
        Map<String, BigDecimal> bal = new LinkedHashMap<>();
        for (Ledger.Account a : l.accounts) bal.put(a.name, a.openingDate.compareTo(on) <= 0 ? a.opening : BigDecimal.ZERO);
        for (Ledger.Tx t : l.txs) {
            if (t.date.compareTo(on) > 0) continue;
            String[] names = "transfer".equals(t.type) ? new String[]{t.account, t.to} : new String[]{t.account};
            for (String n : names) if (bal.containsKey(n)) bal.put(n, bal.get(n).add(delta(t, n)));
        }
        Map<String, BigDecimal> out = new LinkedHashMap<>(bal);
        for (Ledger.Account a : l.accounts) {
            Fd fd = fd(a.name);
            if (fd != null && fd.open()) {
                if (fd.start.compareTo(on) <= 0) out.put(a.name, bal.get(a.name).add(fdValue(fd, date(on))).subtract(fd.principal));
                continue;
            }
            Snap last = null;
            for (Snap s : snaps) {
                if (s.account.equals(a.name) && s.date.compareTo(on) <= 0 && (last == null || s.date.compareTo(last.date) >= 0)) last = s;
            }
            if (last == null) continue;
            BigDecimal later = BigDecimal.ZERO;
            for (Ledger.Tx t : l.txs) {
                if (t.date.compareTo(last.date) > 0 && t.date.compareTo(on) <= 0) later = later.add(delta(t, a.name));
            }
            out.put(a.name, last.value.add(later));
        }
        return out;
    }

    // ------------------------------------------------------------ phone-only mode: the saved copy

    /** The wealth rows as they'd sit in the laptop's CSV files, with ids given to new ones. */
    JSONObject toState() {
        Map<String, String> policyIds = new java.util.HashMap<>();
        int nextPolicy = nextId(policies, p -> p.id);
        for (Policy p : policies) {
            if (!p.pending()) continue;
            String id = Integer.toString(nextPolicy++);
            policyIds.put(p.key(), id);
            p.id = id;
            p.opId = null;
        }
        int nextRec = nextId(recs, r -> r.id);
        for (Rec r : recs) {
            if (r.pending()) {
                r.id = Integer.toString(nextRec++);
                r.opId = null;
            }
            if (policyIds.containsKey(r.policy)) r.policy = policyIds.get(r.policy);
        }
        int nextGoal = nextId(goals, g -> g.id);
        for (Goal g : goals) {
            if (!g.pending()) continue;
            g.id = Integer.toString(nextGoal++);
            g.opId = null;
        }
        JSONArray ra = new JSONArray(), fa = new JSONArray(), pa = new JSONArray(), ga = new JSONArray(), va = new JSONArray();
        List<Rec> byId = new ArrayList<>(recs);
        Collections.sort(byId, (x, y) -> Long.compare(toLong(x.id), toLong(y.id)));
        for (Rec r : byId) {
            ra.put(Store.json("id", r.id, "name", r.name, "kind", r.kind, "type", r.type, "amount", Ledger.plain(r.amount),
                    "account", r.account, "to", r.to, "category", r.category, "every", r.every, "day", Integer.toString(r.day),
                    "start", r.start, "end", r.end, "last_paid", r.lastPaid, "policy", r.policy));
        }
        for (Fd f : fds) {
            fa.put(Store.json("account", f.account, "principal", Ledger.plain(f.principal), "rate", Ledger.plain(f.rate),
                    "start", f.start, "maturity", f.maturity, "compounding", f.compounding, "payout", f.payout, "status", f.status));
        }
        for (Policy p : policies) {
            pa.put(Store.json("id", p.id, "name", p.name, "type", p.type, "insurer", p.insurer, "number", p.number,
                    "cover", Ledger.plain(p.cover), "premium", Ledger.plain(p.premium), "every", p.every, "renews", p.renews,
                    "members", p.members, "notes", p.notes));
        }
        for (Goal g : goals) {
            StringBuilder params = new StringBuilder();
            for (Map.Entry<String, String> e : g.params.entrySet()) {
                if (params.length() > 0) params.append(';');
                params.append(e.getKey()).append('=').append(e.getValue());
            }
            ga.put(Store.json("id", g.id, "name", g.name, "kind", g.kind, "target", Ledger.plain(g.target), "date", g.date,
                    "inflation", g.inflation, "return", g.ret, "accounts", g.accounts, "params", params.toString(), "notes", g.notes));
        }
        for (Snap v : snaps) va.put(Store.json("date", v.date, "account", v.account, "value", Ledger.plain(v.value)));
        JSONArray pl = new JSONArray();
        for (String k : Plan.KEYS) if (plan.containsKey(k)) pl.put(Store.json("key", k, "value", plan.get(k)));
        return Store.json("recurring", ra, "fds", fa, "policies", pa, "goal_rows", ga, "values", va, "plan", pl);
    }

    private static <T> int nextId(List<T> rows, java.util.function.Function<T, String> id) {
        long max = 0;
        for (T r : rows) max = Math.max(max, toLong(id.apply(r)));
        return (int) max + 1;
    }

    private static long toLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static BigDecimal delta(Ledger.Tx t, String account) {
        BigDecimal d = BigDecimal.ZERO;
        if (t.account.equals(account)) {
            d = "income".equals(t.type) ? t.amount : t.amount.negate();
        }
        if ("transfer".equals(t.type) && t.to.equals(account)) d = d.add(t.amount);
        return d;
    }

    BigDecimal bookOn(String account, String on) {
        Ledger.Account a = l.account(account);
        BigDecimal b = a == null ? BigDecimal.ZERO : a.opening;
        for (Ledger.Tx t : l.txs) if (t.date.compareTo(on) <= 0) b = b.add(delta(t, account));
        return b;
    }

    static BigDecimal fdValue(Fd fd, LocalDate on) {
        BigDecimal p = fd.principal;
        if ("payout".equals(fd.payout) || fd.start.isEmpty()) return p;
        LocalDate start = date(fd.start);
        LocalDate end = fd.maturity.isEmpty() ? on : date(fd.maturity);
        LocalDate d = on.isBefore(end) ? on : end;
        if (!d.isAfter(start)) return p;
        double r = fd.rate.doubleValue() / 100, years = ChronoUnit.DAYS.between(start, d) / 365.0;
        double v;
        if ("simple".equals(fd.compounding)) v = p.doubleValue() * (1 + r * years);
        else {
            int n = COMPOUND.getOrDefault(fd.compounding, 4);
            v = p.doubleValue() * Math.pow(1 + r / n, n * years);
        }
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    BigDecimal maturityValue(Fd fd) {
        return fd.maturity.isEmpty() ? null : fdValue(fd, date(fd.maturity));
    }

    BigDecimal netWorth() {
        BigDecimal s = BigDecimal.ZERO;
        for (Ledger.Account a : l.accounts) s = s.add(a.value);
        return s;
    }

    /** Cash, equity, debt, gold: what you own, by kind. */
    Map<String, BigDecimal> allocation() {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (String c : new String[]{"equity", "debt", "gold", "cash"}) out.put(c, BigDecimal.ZERO);
        for (Ledger.Account a : l.accounts) {
            String c = classOf(a.type);
            if (out.containsKey(c) && a.value.signum() > 0) out.put(c, out.get(c).add(a.value));
        }
        return out;
    }

    BigDecimal avgMonthlyExpense() {
        LocalDate on = LocalDate.now(), first = null;
        for (Ledger.Tx t : l.txs) {
            LocalDate d = date(t.date);
            if (first == null || d.isBefore(first)) first = d;
        }
        if (first == null) return BigDecimal.ZERO;
        LocalDate since = on.minusDays(89).isAfter(first) ? on.minusDays(89) : first;
        long days = ChronoUnit.DAYS.between(since, on) + 1;
        BigDecimal total = BigDecimal.ZERO;
        for (Ledger.Tx t : l.txs) {
            if (!"expense".equals(t.type)) continue;
            LocalDate d = date(t.date);
            if (!d.isBefore(since) && !d.isAfter(on)) total = total.add(t.amount);
        }
        if (days <= 0) return BigDecimal.ZERO;
        return total.multiply(new BigDecimal("30.44")).divide(BigDecimal.valueOf(days), 0, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------ schedules

    static LocalDate addMonths(LocalDate d, int m, int day) {
        LocalDate x = d.withDayOfMonth(1).plusMonths(m);
        return x.withDayOfMonth(Math.min(day, x.lengthOfMonth()));
    }

    /** First instalment strictly after `after` (null = the first ever), or null when it has ended. */
    static LocalDate scheduleAfter(Rec r, LocalDate after) {
        int every = EVERY.getOrDefault(r.every, 1);
        if (r.start.isEmpty()) return null;
        LocalDate start = date(r.start);
        LocalDate end = r.end.isEmpty() ? null : date(r.end);
        LocalDate base = start.withDayOfMonth(1);
        int k0 = 0;
        if (after != null && after.isAfter(base)) {
            k0 = Math.max(0, (int) (ChronoUnit.MONTHS.between(base, after.withDayOfMonth(1)) / every) - 1);
        }
        for (int k = k0; k < k0 + 2400; k++) {
            LocalDate d = addMonths(base, k * every, r.day);
            if (d.isBefore(start) || (after != null && !d.isAfter(after))) continue;
            return end != null && d.isAfter(end) ? null : d;
        }
        return null;
    }

    private static boolean matches(Rec r, Ledger.Tx t) {
        if (t.amount.compareTo(r.amount) != 0) return false;
        if ("transfer".equals(r.type)) return "transfer".equals(t.type) && t.account.equals(r.account) && t.to.equals(r.to);
        return t.type.equals(r.type) && t.account.equals(r.account);
    }

    /** Next unpaid instalment: one counts as paid when marked paid, or when an entry with the same
     *  accounts and amount exists within 5 days of it (say, from a bank SMS). */
    LocalDate nextDue(Rec r, LocalDate on) {
        LocalDate last = r.lastPaid.isEmpty() ? null : date(r.lastPaid);
        Map<Ledger.Tx, Boolean> used = new IdentityHashMap<>();
        for (int n = 0; n < 600; n++) {
            LocalDate d = scheduleAfter(r, last);
            if (d == null || d.isAfter(on.plusDays(400))) return d;
            Ledger.Tx hit = null;
            for (Ledger.Tx t : l.txs) {
                if (!used.containsKey(t) && matches(r, t) && Math.abs(ChronoUnit.DAYS.between(date(t.date), d)) <= 5) {
                    hit = t;
                    break;
                }
            }
            if (hit == null) return d;
            used.put(hit, true);
            last = d;
        }
        return null;
    }

    static BigDecimal monthlyAmount(Rec r) {
        return r.amount.divide(BigDecimal.valueOf(EVERY.getOrDefault(r.every, 1)), 2, RoundingMode.HALF_UP);
    }

    static boolean active(Rec r) {
        return r.end.isEmpty() || !date(r.end).isBefore(LocalDate.now());
    }

    /** Everything due in the next `days` days, overdue first. */
    List<Due> due(int days) {
        LocalDate on = LocalDate.now(), until = on.plusDays(days);
        List<Due> out = new ArrayList<>();
        Set<String> linked = new HashSet<>();
        for (Rec r : recs) {
            if (!r.policy.isEmpty()) linked.add(r.policy);
            LocalDate d = nextDue(r, on);
            if (d == null || d.isAfter(until)) continue;
            Due x = new Due();
            x.kind = "recurring";
            x.rec = r;
            x.name = r.name;
            x.date = d.toString();
            x.amount = r.amount;
            x.overdue = d.isBefore(on);
            out.add(x);
        }
        for (Fd f : fds) {
            if (!f.open() || f.maturity.isEmpty() || date(f.maturity).isAfter(until)) continue;
            Due x = new Due();
            x.kind = "fd";
            x.fd = f;
            x.name = f.account + " matures";
            x.date = f.maturity;
            x.amount = maturityValue(f);
            x.overdue = date(f.maturity).isBefore(on);
            out.add(x);
        }
        for (Policy p : policies) {
            if (p.renews.isEmpty() || linked.contains(p.key()) || date(p.renews).isAfter(until)) continue;
            Due x = new Due();
            x.kind = "policy";
            x.policy = p;
            x.name = p.name + " renews";
            x.date = p.renews;
            x.amount = p.premium;
            x.overdue = date(p.renews).isBefore(on);
            out.add(x);
        }
        out.sort((a, b) -> a.date.compareTo(b.date));
        return out;
    }

    // ------------------------------------------------------------ goals

    List<Status> goalStatuses() {
        Set<String> taken = new HashSet<>();
        for (Goal g : goals) if (!"corpus".equals(g.kind)) taken.addAll(g.linked());
        List<String> invest = new ArrayList<>();
        for (Ledger.Account a : l.accounts) if (INVEST.contains(classOf(a.type))) invest.add(a.name);
        List<Status> out = new ArrayList<>();
        for (Goal g : goals) out.add(status(g, taken, invest));
        out.sort((a, b) -> {
            boolean ca = "corpus".equals(a.goal.kind), cb = "corpus".equals(b.goal.kind);
            if (ca != cb) return ca ? -1 : 1;
            return a.date.compareTo(b.date);
        });
        return out;
    }

    Status status(Goal g, Set<String> taken, List<String> invest) {
        Status s = new Status();
        s.goal = g;
        LocalDate on = LocalDate.now();
        double infl = pct(g.inflation, 6), ret = pct(g.ret, 7);
        boolean corpus = "corpus".equals(g.kind);
        if (corpus) {
            for (String n : invest) if (!taken.contains(n)) s.accounts.add(n);
            s.age = toInt(g.params.get("age"), 25);
            s.retire = toInt(g.params.get("retire"), 60);
            s.life = toInt(g.params.get("life"), 85);
            double post = pct(g.params.get("post"), 7);
            BigDecimal ex = Ledger.parse(g.params.get("expense"));
            double exp = ex != null ? ex.doubleValue() : avgMonthlyExpense().doubleValue();
            int years = Math.max(0, s.retire - s.age);
            s.months = years * 12;
            double annual = exp * 12 * Math.pow(1 + infl, years);
            int m = Math.max(1, s.life - s.retire);
            BigDecimal own = Ledger.parse(g.params.get("target"));
            s.customTarget = own != null && own.signum() > 0;
            if (s.customTarget) s.target = own.doubleValue();
            else s.target = Math.abs(post - infl) > 1e-12
                    ? annual * (1 - Math.pow((1 + infl) / (1 + post), m)) / (post - infl) * (1 + post)
                    : annual * m;
            s.targetToday = s.target / Math.pow(1 + infl, years);
            s.date = addMonths(on, s.months, on.getDayOfMonth()).toString();
            s.monthlyExpense = exp;
            s.expenseAtFreedom = annual / 12;
        } else {
            s.accounts.addAll(g.linked());
            s.date = g.date;
            s.months = g.date.isEmpty() ? 0 : monthsBetween(on, date(g.date));
            s.target = g.target.doubleValue() * Math.pow(1 + infl, Math.max(s.months, 0) / 12.0);
        }
        for (String n : s.accounts) {
            Ledger.Account a = l.account(n);
            if (a != null) s.have += a.value.doubleValue();
        }
        for (Rec r : recs) {
            if ("transfer".equals(r.type) && s.accounts.contains(r.to) && active(r)) s.monthly += monthlyAmount(r).doubleValue();
        }
        double i = Math.pow(1 + ret, 1.0 / 12) - 1;
        double growth = s.months > 0 ? Math.pow(1 + i, s.months) : 1;
        double fvHave = s.have * growth;
        double fvSip = i > 0 ? s.monthly * ((growth - 1) / i) : s.monthly * s.months;
        if (s.months <= 0) s.need = Math.max(0, s.target - s.have);
        else if (fvHave >= s.target) s.need = 0;
        else s.need = i > 0 ? (s.target - fvHave) * i / (growth - 1) : (s.target - fvHave) / s.months;
        s.projected = fvHave + fvSip;
        if (s.have >= s.target) s.status = "done";
        else if (s.projected >= s.target * 0.99) s.status = "on_track";
        else s.status = "behind";
        s.progress = s.target > 0 ? Math.min(1, Math.max(0, s.have / s.target)) : 0;
        if (!corpus && !"done".equals(s.status) && (s.monthly > 0 || s.have > 0)) {
            double v = s.have, today = g.target.doubleValue();
            for (int k = 1; k <= 600; k++) {
                v = v * (1 + i) + s.monthly;
                if (v >= today * Math.pow(1 + infl, k / 12.0)) {
                    s.eta = addMonths(on, k, 1).toString().substring(0, 7);
                    break;
                }
            }
        }
        return s;
    }

    static int monthsBetween(LocalDate a, LocalDate b) {
        return (b.getYear() - a.getYear()) * 12 + (b.getMonthValue() - a.getMonthValue()) - (b.getDayOfMonth() < a.getDayOfMonth() ? 1 : 0);
    }

    // ------------------------------------------------------------ small helpers

    static Map<String, String> parseParams(String s) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : (s == null ? "" : s).split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return out;
    }

    static double pct(String s, double def) {
        BigDecimal v = Ledger.parse(s == null ? null : s.replace("%", ""));
        return (v == null ? def : v.doubleValue()) / 100;
    }

    static LocalDate date(String s) {
        try {
            return LocalDate.parse(s);
        } catch (Exception e) {
            return LocalDate.now();
        }
    }

    private static String orToday(String s) {
        return s == null || s.trim().isEmpty() ? LocalDate.now().toString() : s.trim();
    }

    static int toInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static BigDecimal orZero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
