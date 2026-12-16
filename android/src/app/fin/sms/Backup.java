package app.fin.sms;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Phone-only mode backups: a .zip of the same CSV files the laptop keeps in data/, so a backup can
 * be restored on another phone or copied into the laptop's data folder (and the other way round).
 * You choose where it goes; Kharcha never sends it anywhere itself.
 */
final class Backup {
    private Backup() {}

    static final String SETTINGS = "kharcha-settings.json";
    private static final int MAX_BYTES = 50 * 1024 * 1024;

    /** file name, state key (null: inside "wealth"), wealth key, columns: matching fin.py and fin_wealth.py. */
    private static final Object[][] FILES = {
            {"accounts.csv", "accounts", null, new String[]{"name", "type", "opening_balance", "opening_date"}},
            {"transactions.csv", "transactions", null, new String[]{"id", "date", "type", "amount", "account", "category", "description", "to_account"}},
            {"budgets.csv", "budgets", null, new String[]{"category", "monthly_limit"}},
            {"values.csv", null, "values", new String[]{"date", "account", "value"}},
            {"fds.csv", null, "fds", new String[]{"account", "principal", "rate", "start", "maturity", "compounding", "payout", "status"}},
            {"recurring.csv", null, "recurring", new String[]{"id", "name", "kind", "type", "amount", "account", "to", "category", "every", "day",
                    "start", "end", "last_paid", "policy"}},
            {"policies.csv", null, "policies", new String[]{"id", "name", "type", "insurer", "number", "cover", "premium", "every", "renews",
                    "members", "notes"}},
            {"goals.csv", null, "goal_rows", new String[]{"id", "name", "kind", "target", "date", "inflation", "return", "accounts", "params", "notes"}},
            {"plan.csv", null, "plan", new String[]{"key", "value"}},
    };
    private static final String[] INBOX = {"id", "msg_id", "received", "sender", "body", "status", "type", "amount",
            "account", "to_account", "category", "description", "date", "last4", "ref", "note", "txn_id", "fingerprint"};

    // ------------------------------------------------------------ saving

    static void write(JSONObject state, OutputStream os) throws IOException {
        JSONObject wealth = state.optJSONObject("wealth");
        try (ZipOutputStream zip = new ZipOutputStream(os)) {
            for (Object[] f : FILES) {
                JSONArray rows = f[1] != null ? state.optJSONArray((String) f[1])
                        : wealth == null ? null : wealth.optJSONArray((String) f[2]);
                put(zip, (String) f[0], csv((String[]) f[3], rows, null));
            }
            Map<String, String> extra = new HashMap<>();
            extra.put("status", "pending");
            JSONArray inbox = state.optJSONArray("inbox");
            if (inbox != null) {
                for (int i = 0; i < inbox.length(); i++) {
                    JSONObject r = inbox.optJSONObject(i);
                    if (r == null) continue;
                    try {
                        r.put("fingerprint", Local.fingerprint(r.optString("sender"), r.optString("body")));
                    } catch (JSONException ignored) {
                    }
                }
            }
            put(zip, "inbox.csv", csv(INBOX, inbox, extra));
            JSONObject settings = Store.json("currency", state.optString("currency", "₹"),
                    "number_grouping", state.optString("grouping", "indian"),
                    "default_account", state.optString("default_account"),
                    "sms_accounts", orEmpty(state.optJSONObject("sms_accounts")),
                    "sms_merchants", orEmpty(state.optJSONObject("sms_merchants")),
                    "shared_sms_seen", state.optJSONArray("inbox_seen") == null ? new JSONArray() : state.optJSONArray("inbox_seen"));
            try {
                put(zip, SETTINGS, settings.toString(2) + "\n");
            } catch (JSONException e) {
                put(zip, SETTINGS, settings + "\n");
            }
        }
    }

    private static JSONObject orEmpty(JSONObject o) {
        return o == null ? new JSONObject() : o;
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /** Same output as Python's csv.DictWriter: \r\n line ends, quotes only where needed. */
    static String csv(String[] cols, JSONArray rows, Map<String, String> fixed) {
        StringBuilder b = new StringBuilder();
        line(b, cols);
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String[] v = new String[cols.length];
            for (int k = 0; k < cols.length; k++) {
                v[k] = fixed != null && fixed.containsKey(cols[k]) ? fixed.get(cols[k]) : r.optString(cols[k]);
            }
            line(b, v);
        }
        return b.toString();
    }

    private static void line(StringBuilder b, String[] v) {
        for (int k = 0; k < v.length; k++) {
            if (k > 0) b.append(',');
            String s = v[k] == null ? "" : v[k];
            if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
                b.append('"').append(s.replace("\"", "\"\"")).append('"');
            } else {
                b.append(s);
            }
        }
        b.append("\r\n");
    }

    // ------------------------------------------------------------ restoring

    /** Reads a backup (or a zip of the laptop's data folder) into the app's saved-copy shape. */
    static JSONObject read(InputStream in) throws IOException {
        Map<String, String> files = new HashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry e;
            byte[] buf = new byte[16 * 1024];
            while ((e = zip.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String name = e.getName().replace('\\', '/');
                name = name.substring(name.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
                if (!name.endsWith(".csv") && !name.equals(SETTINGS) && !name.equals("config.json")) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = zip.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("This file is too big to be a Kharcha backup.");
                    out.write(buf, 0, n);
                }
                files.put(name, out.toString("UTF-8"));
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("Couldn't read this file. Pick a Kharcha backup (.zip).");
        }
        if (!files.containsKey("accounts.csv") && !files.containsKey("transactions.csv")) {
            throw new IOException("This isn't a Kharcha backup: it has no accounts.csv or transactions.csv.");
        }
        JSONObject state = Local.blank();
        JSONObject wealth = new JSONObject();
        try {
            for (Object[] f : FILES) {
                JSONArray rows = rows(files.get((String) f[0]), (String[]) f[3]);
                if (f[1] != null) state.put((String) f[1], rows);
                else wealth.put((String) f[2], rows);
            }
            state.put("wealth", wealth);
            JSONArray inbox = new JSONArray();
            long next = 1;
            JSONArray all = rows(files.get("inbox.csv"), INBOX);
            for (int i = 0; i < all.length(); i++) {
                JSONObject r = all.getJSONObject(i);
                try {
                    next = Math.max(next, Long.parseLong(r.optString("id")) + 1);
                } catch (NumberFormatException ignored) {
                }
                String st = r.optString("status");
                if (st.isEmpty() || "pending".equals(st)) inbox.put(r);
            }
            state.put("inbox", inbox).put("next_inbox_id", next);
            String s = files.containsKey(SETTINGS) ? files.get(SETTINGS) : files.get("config.json");
            if (s != null) {
                JSONObject cfg = new JSONObject(s.trim().isEmpty() ? "{}" : s);
                // Only these: a laptop's config.json also holds its PIN and paired phones, which never belong here.
                if (!cfg.optString("currency").isEmpty()) state.put("currency", cfg.optString("currency"));
                if (!cfg.optString("number_grouping").isEmpty()) state.put("grouping", cfg.optString("number_grouping"));
                state.put("default_account", cfg.optString("default_account"));
                if (cfg.optJSONObject("sms_accounts") != null) state.put("sms_accounts", cfg.getJSONObject("sms_accounts"));
                if (cfg.optJSONObject("sms_merchants") != null) state.put("sms_merchants", cfg.getJSONObject("sms_merchants"));
                if (cfg.optJSONArray("shared_sms_seen") != null) state.put("inbox_seen", cfg.getJSONArray("shared_sms_seen"));
            }
        } catch (JSONException e) {
            throw new IOException("Couldn't read the settings in this backup.");
        }
        return state;
    }

    /** "8 accounts · 412 entries" for the restore question. */
    static String summary(JSONObject state) {
        int a = state.optJSONArray("accounts") == null ? 0 : state.optJSONArray("accounts").length();
        int t = state.optJSONArray("transactions") == null ? 0 : state.optJSONArray("transactions").length();
        return a + (a == 1 ? " account · " : " accounts · ") + t + (t == 1 ? " entry" : " entries");
    }

    /** CSV text with a header row into JSON objects; only the known columns are kept. */
    static JSONArray rows(String text, String[] cols) throws JSONException {
        JSONArray out = new JSONArray();
        if (text == null) return out;
        if (text.startsWith("﻿")) text = text.substring(1);
        List<List<String>> lines = parse(text);
        if (lines.isEmpty()) return out;
        List<String> head = lines.get(0);
        for (int i = 1; i < lines.size(); i++) {
            List<String> l = lines.get(i);
            if (l.size() == 1 && l.get(0).isEmpty()) continue;
            JSONObject o = new JSONObject();
            for (String c : cols) {
                int k = head.indexOf(c);
                o.put(c, k >= 0 && k < l.size() ? l.get(k) : "");
            }
            out.put(o);
        }
        return out;
    }

    static List<List<String>> parse(String s) {
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                        f.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    f.append(ch);
                }
                continue;
            }
            if (ch == '"') {
                quoted = true;
                any = true;
            } else if (ch == ',') {
                row.add(f.toString());
                f.setLength(0);
                any = true;
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++;
                row.add(f.toString());
                f.setLength(0);
                out.add(row);
                row = new ArrayList<>();
                any = false;
            } else {
                f.append(ch);
                any = true;
            }
        }
        if (any || f.length() > 0) {
            row.add(f.toString());
            out.add(row);
        }
        return out;
    }
}
