package app.fin.sms;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Phone-only mode: the phone keeps your finances itself, no laptop needed.
 * Changes are applied exactly as the app already shows them (Ledger and Wealth), then saved as the
 * new copy. Bank SMS you share are read here, the same way the laptop's fin_sms.py reads them.
 */
final class Local {
    private static final int MAX_SEEN = 1000;

    private Local() {}

    static JSONObject blank() {
        return Store.json("currency", "₹", "grouping", "indian", "default_account", "",
                "accounts", new JSONArray(), "transactions", new JSONArray(), "budgets", new JSONArray(),
                "inbox", new JSONArray(), "wealth", new JSONObject());
    }

    /** Saves changes and shared SMS waiting on this phone into its copy of your finances. */
    static synchronized void commit(Context c) {
        if (!Store.phoneOnly(c)) return;
        Object[] snap = Store.snapshot(c);
        JSONObject state = snap[0] == null ? blank() : (JSONObject) snap[0];
        JSONArray ops = (JSONArray) snap[1];
        JSONArray queue = Store.queue(c);
        if (ops.length() == 0 && queue.length() == 0 && snap[0] != null) return;

        Ledger l = Ledger.from(state, ops);
        JSONObject cards = copy(state.optJSONObject("sms_accounts"));
        JSONObject merchants = copy(state.optJSONObject("sms_merchants"));
        Set<String> opIds = new HashSet<>();
        for (int i = 0; i < ops.length(); i++) {
            JSONObject op = ops.optJSONObject(i);
            if (op == null) continue;
            opIds.add(op.optString("op_id"));
            JSONObject f = op.optJSONObject("fields");
            if (f != null && "review".equals(op.optString("kind")) && "save".equals(f.optString("action"))) {
                learn(state, f, l, cards, merchants);
            }
        }
        JSONObject out = l.toState(state);
        Set<String> smsIds = new HashSet<>();
        try {
            out.put("sms_accounts", cards).put("sms_merchants", merchants);
            readShared(out, queue, l, smsIds);
        } catch (JSONException ignored) {
        }
        Store.commit(c, out, opIds, smsIds);
    }

    /** Remembers which account a card's last digits belong to, and a shop's category, as fin_sms.learn does. */
    private static void learn(JSONObject state, JSONObject f, Ledger l, JSONObject cards, JSONObject merchants) {
        JSONArray in = state.optJSONArray("inbox");
        JSONObject item = null;
        for (int i = 0; in != null && i < in.length(); i++) {
            JSONObject o = in.optJSONObject(i);
            if (o != null && o.optString("id").equals(f.optString("id"))) item = o;
        }
        if (item == null) return;
        try {
            String account = l.matchAccount(f.optString("account"));
            if (f.optBoolean("remember") && !item.optString("last4").isEmpty() && !account.isEmpty()) {
                cards.put(item.optString("last4"), account);
            }
            String merchant = item.optString("description").trim().toLowerCase(Locale.ROOT);
            String cat = f.optString("category").trim();
            if (!merchant.isEmpty() && !cat.isEmpty() && !"Transfer".equals(cat)) merchants.put(merchant, cat);
        } catch (JSONException ignored) {
        }
    }

    /** Turns shared bank SMS into drafts waiting in Activity. Ones that aren't transactions are dropped. */
    private static void readShared(JSONObject out, JSONArray queue, Ledger l, Set<String> smsIds) throws JSONException {
        JSONArray inbox = out.optJSONArray("inbox");
        if (inbox == null) out.put("inbox", inbox = new JSONArray());
        JSONArray seen = out.optJSONArray("inbox_seen");
        if (seen == null) seen = new JSONArray();
        Set<String> seenSet = new HashSet<>();
        for (int i = 0; i < seen.length(); i++) seenSet.add(seen.optString(i));
        long next = out.optLong("next_inbox_id", 1);
        for (int i = 0; i < inbox.length(); i++) next = Math.max(next, toLong(inbox.optJSONObject(i).optString("id")) + 1);

        Map<String, String> remembered = toMap(out.optJSONObject("sms_accounts"));
        Map<String, String> learned = toMap(out.optJSONObject("sms_merchants"));
        Set<String> existing = new HashSet<>(l.budgets.keySet());
        for (Ledger.Tx t : l.txs) if (!t.category.isEmpty()) existing.add(t.category);

        for (int i = 0; i < queue.length(); i++) {
            JSONObject m = queue.optJSONObject(i);
            if (m == null) continue;
            smsIds.add(m.optString("id"));
            String sender = m.optString("sender"), body = m.optString("body");
            String fp = fingerprint(sender, body);
            if (!seenSet.add(fp)) continue;
            seen.put(fp);
            LocalDateTime received = Instant.ofEpochMilli(m.optLong("received", System.currentTimeMillis()))
                    .atZone(ZoneId.systemDefault()).toLocalDateTime();
            SmsParse.Draft d = SmsParse.parse(sender, body, received.toLocalDate());
            if (d == null) continue;              // not a transaction: nothing kept
            String[] acc = SmsParse.guessAccounts(d, l.accounts, remembered);
            JSONObject row = Store.json("id", Long.toString(next++),
                    "received", received.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                    "sender", sender, "body", body, "type", d.type, "amount", d.amount, "account", acc[0],
                    "to_account", acc[1], "category", SmsParse.guessCategory(d, body, existing, learned),
                    "description", d.description, "date", d.date, "last4", d.last4, "ref", d.ref, "note", "");
            String dup = duplicateHint(row, inbox, l);
            row.put("note", acc[2].isEmpty() ? dup : dup.isEmpty() ? acc[2] : acc[2] + "; " + dup);
            inbox.put(row);
        }
        while (seen.length() > MAX_SEEN) seen.remove(0);
        out.put("inbox_seen", seen).put("next_inbox_id", next);
    }

    /** Flags likely double counting, e.g. a card bill payment seen from both the bank and the card. */
    static String duplicateHint(JSONObject row, JSONArray inbox, Ledger l) {
        LocalDate d0;
        try {
            d0 = LocalDate.parse(row.optString("date"));
        } catch (RuntimeException e) {
            return "";
        }
        BigDecimal amt = Ledger.parse(row.optString("amount"));
        if (amt == null) return "";
        String ref = row.optString("ref");
        if (!ref.isEmpty()) {
            for (int i = 0; i < inbox.length(); i++) {
                JSONObject r = inbox.optJSONObject(i);
                if (r != null && ref.equals(r.optString("ref"))) return "same reference as inbox item " + r.optString("id");
            }
        }
        String type = row.optString("type");
        for (int i = 0; i < inbox.length(); i++) {
            JSONObject r = inbox.optJSONObject(i);
            if (r == null) continue;
            BigDecimal a = Ledger.parse(r.optString("amount"));
            boolean typeOk = type.equals(r.optString("type")) || "transfer".equals(type) || "transfer".equals(r.optString("type"));
            if (a != null && a.compareTo(amt) == 0 && near(r.optString("date"), d0) && typeOk) {
                return "maybe duplicate of inbox item " + r.optString("id");
            }
        }
        for (Ledger.Tx t : l.txs) {
            if (t.amount.compareTo(amt) == 0 && near(t.date, d0)) return "maybe already recorded as #" + t.id;
        }
        return "";
    }

    private static boolean near(String ds, LocalDate d0) {
        try {
            return Math.abs(LocalDate.parse(ds).toEpochDay() - d0.toEpochDay()) <= 3;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String fingerprint(String sender, String body) {
        String norm = (body == null ? "" : body).replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest(((sender == null ? "" : sender).toUpperCase(Locale.ROOT) + "|" + norm).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(norm.hashCode());
        }
    }

    private static JSONObject copy(JSONObject o) {
        try {
            return o == null ? new JSONObject() : new JSONObject(o.toString());
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static Map<String, String> toMap(JSONObject o) {
        Map<String, String> m = new HashMap<>();
        if (o == null) return m;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            m.put(k, o.optString(k));
        }
        return m;
    }

    private static long toLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
