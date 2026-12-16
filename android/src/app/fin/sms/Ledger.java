package app.fin.sms;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Your finances as the app shows them: the last copy from the laptop, with changes made on the
 * phone (not yet on the laptop) applied on top. Mirrors the sums in fin.py.
 */
final class Ledger {
    static final String[] TYPES = {"expense", "income", "transfer"};

    static final class Account {
        String name = "", type = "", openingDate = "", valuedOn = "";
        /** balance: opening + entries (for an investment, what you put in). value: what it's worth today. */
        BigDecimal opening = BigDecimal.ZERO, balance = BigDecimal.ZERO, value = BigDecimal.ZERO, invested = BigDecimal.ZERO;
        /** A lent-out or loan account that's settled (back to zero after some entries): kept for history, hidden from choices. */
        boolean closed;
        String cls() { return Wealth.classOf(type); }
    }

    static final class Tx {
        String id = "", date = "", type = "", account = "", category = "", description = "", to = "";
        BigDecimal amount = BigDecimal.ZERO;
        /** Set while this entry hasn't reached the laptop yet: the change that created it. */
        String opId;
        int seq;
        boolean pending() { return opId != null; }
        String title() { return description.isEmpty() ? category : description; }
    }

    /** A bank SMS waiting for review. */
    static final class Item {
        String id = "", received = "", sender = "", body = "", type = "", account = "", to = "", category = "",
                description = "", date = "", last4 = "", ref = "", note = "";
        BigDecimal amount = BigDecimal.ZERO;
    }

    static final class Month {
        BigDecimal income = BigDecimal.ZERO, spent = BigDecimal.ZERO;
        final Map<String, BigDecimal> spentBy = new HashMap<>(), incomeBy = new HashMap<>();
    }

    boolean loaded;
    String currency = "₹", grouping = "indian", defaultAccount = "";
    final List<Account> accounts = new ArrayList<>();
    final List<Tx> txs = new ArrayList<>();
    final Map<String, BigDecimal> budgets = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    final List<Item> inbox = new ArrayList<>();
    final Set<String> knownLast4 = new HashSet<>();
    final Wealth w = new Wealth(this);

    static Ledger load(Context c) {
        Object[] snap = Store.snapshot(c);
        return from((JSONObject) snap[0], (JSONArray) snap[1]);
    }

    /** The saved copy with these changes applied on top. */
    static Ledger from(JSONObject state, JSONArray ops) {
        Ledger l = new Ledger();
        if (state != null) l.read(state);
        for (int i = 0; ops != null && i < ops.length(); i++) l.apply(ops.optJSONObject(i));
        l.finish();
        return l;
    }

    /**
     * Phone-only mode: everything above as one saved copy (same shape the laptop sends), with ids given
     * to new entries. base supplies the settings this class doesn't keep (currency, learned cards…).
     */
    JSONObject toState(JSONObject base) {
        JSONObject out;
        try {
            out = base == null ? new JSONObject() : new JSONObject(base.toString());
        } catch (JSONException e) {
            out = new JSONObject();
        }
        JSONArray acc = new JSONArray(), tx = new JSONArray(), bud = new JSONArray(), in = new JSONArray();
        for (Account a : accounts) {
            acc.put(Store.json("name", a.name, "type", a.type, "opening_balance", plain(a.opening), "opening_date", a.openingDate));
        }
        long next = 0;
        for (Tx t : txs) if (!t.pending() && t.id.matches("\\d{1,18}")) next = Math.max(next, Long.parseLong(t.id));
        List<Tx> fresh = new ArrayList<>();
        for (Tx t : txs) if (t.pending()) fresh.add(t);
        Collections.sort(fresh, (a, b) -> a.seq - b.seq);
        for (Tx t : fresh) {
            t.id = Long.toString(++next);
            t.opId = null;
        }
        List<Tx> byId = new ArrayList<>(txs);
        Collections.sort(byId, (a, b) -> Long.compare(num(a.id), num(b.id)));
        for (Tx t : byId) {
            tx.put(Store.json("id", t.id, "date", t.date, "type", t.type, "amount", plain(t.amount), "account", t.account,
                    "category", t.category, "description", t.description, "to_account", t.to));
        }
        for (Map.Entry<String, BigDecimal> e : budgets.entrySet()) {
            bud.put(Store.json("category", e.getKey(), "monthly_limit", plain(e.getValue())));
        }
        for (Item i : inbox) {
            in.put(Store.json("id", i.id, "received", i.received, "sender", i.sender, "body", i.body, "type", i.type,
                    "amount", plain(i.amount), "account", i.account, "to_account", i.to, "category", i.category,
                    "description", i.description, "date", i.date, "last4", i.last4, "ref", i.ref, "note", i.note));
        }
        try {
            out.put("accounts", acc).put("transactions", tx).put("budgets", bud).put("inbox", in)
                    .put("wealth", w.toState()).put("generated", java.time.LocalDateTime.now().toString());
        } catch (JSONException ignored) {
        }
        return out;
    }

    private void read(JSONObject s) {
        loaded = true;
        currency = s.optString("currency", "₹");
        grouping = s.optString("grouping", "indian");
        if (grouping.isEmpty() && "₹".equals(currency)) grouping = "indian";   // lakhs and crores read naturally in rupees
        defaultAccount = s.optString("default_account", "");
        JSONArray a = s.optJSONArray("accounts");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Account x = new Account();
            x.name = o.optString("name");
            x.type = o.optString("type");
            x.opening = orZero(parse(o.optString("opening_balance")));
            x.openingDate = o.optString("opening_date");
            accounts.add(x);
        }
        JSONArray t = s.optJSONArray("transactions");
        for (int i = 0; t != null && i < t.length(); i++) {
            JSONObject o = t.optJSONObject(i);
            if (o == null) continue;
            Tx x = new Tx();
            x.id = o.optString("id");
            x.date = o.optString("date");
            x.type = o.optString("type");
            x.amount = orZero(parse(o.optString("amount")));
            x.account = o.optString("account");
            x.category = o.optString("category");
            x.description = o.optString("description");
            x.to = o.optString("to_account");
            txs.add(x);
        }
        JSONArray b = s.optJSONArray("budgets");
        for (int i = 0; b != null && i < b.length(); i++) {
            JSONObject o = b.optJSONObject(i);
            BigDecimal v = o == null ? null : parse(o.optString("monthly_limit"));
            if (v != null && v.signum() > 0) budgets.put(o.optString("category"), v);
        }
        JSONArray in = s.optJSONArray("inbox");
        for (int i = 0; in != null && i < in.length(); i++) {
            JSONObject o = in.optJSONObject(i);
            if (o == null) continue;
            Item x = new Item();
            x.id = o.optString("id");
            x.received = o.optString("received");
            x.sender = o.optString("sender");
            x.body = o.optString("body");
            x.type = o.optString("type");
            x.amount = orZero(parse(o.optString("amount")));
            x.account = o.optString("account");
            x.to = o.optString("to_account");
            x.category = o.optString("category");
            x.description = o.optString("description");
            x.date = o.optString("date");
            x.last4 = o.optString("last4");
            x.ref = o.optString("ref");
            x.note = o.optString("note");
            inbox.add(x);
        }
        JSONObject m = s.optJSONObject("sms_accounts");
        if (m != null) for (java.util.Iterator<String> it = m.keys(); it.hasNext(); ) knownLast4.add(it.next());
        JSONObject wj = s.optJSONObject("wealth");
        if (wj != null) w.read(wj);
    }

    private void apply(JSONObject op) {
        if (op == null) return;
        String opId = op.optString("op_id");
        JSONObject f = op.optJSONObject("fields");
        if (f == null) f = new JSONObject();
        switch (op.optString("kind")) {
            case "add":
                addPending(f, opId);
                break;
            case "delete": {
                final String id = f.optString("id");
                txs.removeIf(t -> !t.pending() && t.id.equals(id));
                break;
            }
            case "review": {
                final String id = f.optString("id");
                inbox.removeIf(i -> i.id.equals(id));
                if ("save".equals(f.optString("action"))) addPending(f, opId);
                break;
            }
            case "budget": {
                String cat = f.optString("category").trim();
                BigDecimal v = parse(f.optString("amount"));
                String name = matchCategory(cat);
                budgets.remove(name);
                if (v != null && v.signum() > 0) budgets.put(name, v);
                break;
            }
            case "account_add": {
                Account x = new Account();
                x.name = f.optString("name").trim();
                x.type = f.optString("type", "bank");
                x.opening = orZero(parse(f.optString("opening")));
                x.openingDate = f.optString("date").isEmpty() ? LocalDate.now().toString() : f.optString("date");
                if (!x.name.isEmpty() && account(x.name) == null) accounts.add(x);
                break;
            }
            default:
                w.apply(op.optString("kind"), f, opId);
        }
    }

    void addPending(JSONObject f, String opId) {
        Tx t = new Tx();
        t.opId = opId;
        t.seq = txs.size();
        t.type = f.optString("type", "expense");
        t.amount = orZero(parse(f.optString("amount")));
        t.account = matchAccount(f.optString("account"));
        t.description = f.optString("description").trim();
        String d = f.optString("date").trim();
        t.date = d.isEmpty() ? LocalDate.now().toString() : d;
        String cat = f.optString("category").trim();
        if ("transfer".equals(t.type)) {
            t.to = matchAccount(f.optString("to"));
            t.category = cat.isEmpty() ? "Transfer" : cat;
        } else {
            t.category = matchCategory(cat);
        }
        txs.add(t);
    }

    private void finish() {
        Map<String, Account> by = new HashMap<>();
        for (Account a : accounts) {
            a.balance = a.opening;
            by.put(a.name, a);
        }
        for (Tx t : txs) {
            Account from = by.get(t.account);
            switch (t.type) {
                case "expense":
                    if (from != null) from.balance = from.balance.subtract(t.amount);
                    break;
                case "income":
                    if (from != null) from.balance = from.balance.add(t.amount);
                    break;
                case "transfer":
                    if (from != null) from.balance = from.balance.subtract(t.amount);
                    Account to = by.get(t.to);
                    if (to != null) to.balance = to.balance.add(t.amount);
                    break;
                default:
            }
        }
        Set<String> used = new HashSet<>();
        for (Tx t : txs) {
            used.add(t.account);
            if (!t.to.isEmpty()) used.add(t.to);
        }
        for (Account a : accounts) a.closed = closable(a.type) && used.contains(a.name) && a.balance.signum() == 0;
        // Newest first; within a day, unsent ones first, then by id.
        Collections.sort(txs, (a, b) -> {
            int c = b.date.compareTo(a.date);
            if (c != 0) return c;
            if (a.pending() != b.pending()) return a.pending() ? -1 : 1;
            if (a.pending()) return b.seq - a.seq;
            return Long.compare(num(b.id), num(a.id));
        });
        w.finish();
    }

    // ------------------------------------------------------------ questions the screens ask

    BigDecimal netWorth() {
        return w.netWorth();
    }

    Month month(String ym) {
        Month m = new Month();
        for (Tx t : txs) {
            if (!t.date.startsWith(ym)) continue;
            if ("expense".equals(t.type)) {
                m.spent = m.spent.add(t.amount);
                m.spentBy.merge(t.category, t.amount, BigDecimal::add);
            } else if ("income".equals(t.type)) {
                m.income = m.income.add(t.amount);
                m.incomeBy.merge(t.category, t.amount, BigDecimal::add);
            }
        }
        return m;
    }

    /** Categories used for this type, most used first. */
    List<String> categories(String type) {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (Tx t : txs) {
            if (type.equals(t.type) && !t.category.isEmpty()) n.merge(t.category, 1, Integer::sum);
        }
        List<String> out = new ArrayList<>(n.keySet());
        out.sort((a, b) -> n.get(b) - n.get(a));
        if ("expense".equals(type)) for (String b : budgets.keySet()) if (!out.contains(b)) out.add(b);
        return out;
    }

    /** Money lent out, or a loan: these close by themselves once settled, like fin.closed_accounts. */
    static boolean closable(String type) {
        return "receivable".equals(type) || "loan".equals(type);
    }

    /** Settled loans, closed: not offered as choices unless asked for. */
    List<String> closedNames() {
        List<String> out = new ArrayList<>();
        for (Account a : accounts) if (a.closed) out.add(a.name);
        return out;
    }

    /** Open account names, the default first, then the most used. */
    List<String> accountNames() {
        Map<String, Integer> n = new HashMap<>();
        for (Tx t : txs) {
            n.merge(t.account, 1, Integer::sum);
            if (!t.to.isEmpty()) n.merge(t.to, 1, Integer::sum);
        }
        List<String> out = new ArrayList<>();
        for (Account a : accounts) if (!a.closed) out.add(a.name);
        out.sort((a, b) -> {
            if (a.equals(defaultAccount) != b.equals(defaultAccount)) return a.equals(defaultAccount) ? -1 : 1;
            return n.getOrDefault(b, 0) - n.getOrDefault(a, 0);
        });
        return out;
    }

    Account account(String name) {
        for (Account a : accounts) if (a.name.equalsIgnoreCase(name.trim())) return a;
        return null;
    }

    String matchAccount(String name) {
        Account a = account(name);
        return a == null ? name.trim() : a.name;
    }

    /** "food" -> "Food" when Food already exists, like fin.py does. */
    String matchCategory(String name) {
        String n = name.trim();
        if (n.isEmpty()) return n;
        for (Tx t : txs) if (t.category.equalsIgnoreCase(n)) return t.category;
        for (String b : budgets.keySet()) if (b.equalsIgnoreCase(n)) return b;
        StringBuilder sb = new StringBuilder();
        boolean up = true;
        for (char ch : n.toCharArray()) {
            sb.append(up ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
            up = !Character.isLetter(ch);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ money

    /** ₹1,23,456 (or ₹1,23,456.50 when there are paise). */
    String fmt(BigDecimal v) {
        BigDecimal a = v.abs().setScale(2, RoundingMode.HALF_UP);
        String num = a.remainder(BigDecimal.ONE).signum() == 0 ? a.setScale(0).toPlainString() : a.toPlainString();
        String whole = num, frac = "";
        int dot = num.indexOf('.');
        if (dot >= 0) {
            whole = num.substring(0, dot);
            frac = num.substring(dot);
        }
        return (v.signum() < 0 ? "−" : "") + currency + group(whole) + frac;
    }

    /** ₹840, ₹5.6K, ₹2.49L, ₹4.43Cr: short amounts for charts and summaries. Lists of entries and forms keep fmt. */
    String cmp(BigDecimal v) {
        return v == null ? "" : cmp(v.doubleValue());
    }

    String cmp(double v) {
        double a = Math.abs(Math.rint(v));
        String sign = v <= -0.5 ? "−" : "", s;
        boolean lakh = "indian".equals(grouping);
        if (lakh && a >= 1e7) s = trim(a / 1e7, 2) + "Cr";
        else if (lakh && a >= 1e5) s = trim(a / 1e5, 2) + "L";
        else if (!lakh && a >= 1e9) s = trim(a / 1e9, 2) + "B";
        else if (!lakh && a >= 1e6) s = trim(a / 1e6, 2) + "M";
        else if (a >= 1e3) s = trim(a / 1e3, a >= 1e5 ? 0 : 1) + "K";
        else s = String.valueOf((long) a);
        return sign + currency + s;
    }

    private static String trim(double x, int places) {
        String s = BigDecimal.valueOf(x).setScale(places, RoundingMode.HALF_UP).toPlainString();
        if (s.contains(".")) {
            while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private String group(String w) {
        if (w.length() <= 3) return w;
        StringBuilder sb = new StringBuilder();
        if ("indian".equals(grouping)) {
            String head = w.substring(0, w.length() - 3), tail = w.substring(w.length() - 3);
            int first = head.length() % 2 == 0 ? 2 : 1;
            sb.append(head, 0, first);
            for (int i = first; i < head.length(); i += 2) sb.append(',').append(head, i, i + 2);
            return sb.append(',').append(tail).toString();
        }
        int first = w.length() % 3 == 0 ? 3 : w.length() % 3;
        sb.append(w, 0, first);
        for (int i = first; i < w.length(); i += 3) sb.append(',').append(w, i, i + 3);
        return sb.toString();
    }

    /** Parses "1,234.50", "₹99", "−4160". Returns null when it isn't a number. */
    static BigDecimal parse(String s) {
        if (s == null) return null;
        String t = s.replace(",", "").replace("₹", "").replace("−", "-").replace(" ", "").trim();
        if (t.isEmpty()) return null;
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String plain(BigDecimal v) {
        return v.stripTrailingZeros().scale() <= 0 ? v.setScale(0, RoundingMode.HALF_UP).toPlainString()
                : v.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal orZero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    private static long num(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }
}
