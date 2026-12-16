package app.fin.sms;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Everything the app keeps on the phone, all in its private storage (never backed up):
 *  - queue.json  bank SMS you shared, waiting to be read (by the laptop, or in phone-only mode by Local)
 *  - state.json  your finances: the last copy the laptop sent, or in phone-only mode the only copy
 *  - ops.json    changes made on the phone (new entries, reviews, budgets…) waiting to be saved
 */
final class Store {
    private static final Object LOCK = new Object();
    private static final int MAX_QUEUE = 2000;
    /** Goes up whenever anything above changes, so the screen knows to redraw. */
    static volatile long version;

    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("fin", Context.MODE_PRIVATE);
    }

    static boolean flag(Context c, String name) { return prefs(c).getBoolean("flag_" + name, false); }
    static void setFlag(Context c, String name) { prefs(c).edit().putBoolean("flag_" + name, true).apply(); }
    static String server(Context c) { return prefs(c).getString("server", ""); }
    static String token(Context c) { return prefs(c).getString("token", ""); }
    static String serverId(Context c) { return prefs(c).getString("server_id", ""); }
    static boolean paired(Context c) { return !token(c).isEmpty() && !server(c).isEmpty(); }

    static void savePairing(Context c, String server, String token, String serverId) {
        prefs(c).edit().putString("server", server).putString("token", token)
                .putString("server_id", serverId).apply();
        version++;
    }

    /** Drops the pairing. Queued SMS and changes stay, so connecting again still delivers them. */
    /** Same laptop, new address (the router handed it a different one). */
    static void setServer(Context c, String server) {
        prefs(c).edit().putString("server", server).apply();
        version++;
    }

    static void forget(Context c) {
        prefs(c).edit().remove("token").remove("server_id").remove("laptop_pending")
                .remove("last_ok").remove("import_offered").apply();
        version++;
    }

    /** Removes the copy of your finances and unsent changes from this phone. */
    static void wipeFinances(Context c) {
        synchronized (LOCK) {
            //noinspection ResultOfMethodCallIgnored
            new File(c.getFilesDir(), "state.json").delete();
            //noinspection ResultOfMethodCallIgnored
            new File(c.getFilesDir(), "ops.json").delete();
        }
        prefs(c).edit().remove("problems").apply();
        version++;
    }

    static void syncResult(Context c, boolean reached) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean("last_reached", reached);
        if (reached) e.putLong("last_ok", System.currentTimeMillis());
        e.apply();
        version++;
    }

    static long lastOk(Context c) { return prefs(c).getLong("last_ok", 0); }
    static boolean lastReached(Context c) { return prefs(c).getBoolean("last_reached", false); }
    static int pendingOnLaptop(Context c) { return prefs(c).getInt("laptop_pending", 0); }
    static void setPendingOnLaptop(Context c, int n) { prefs(c).edit().putInt("laptop_pending", n).apply(); }

    /** A one-off message for the connect screen (e.g. after the laptop forgot this phone). */
    static void setNotice(Context c, String msg) { prefs(c).edit().putString("notice", msg).apply(); }
    static String takeNotice(Context c) {
        String m = prefs(c).getString("notice", "");
        if (!m.isEmpty()) prefs(c).edit().remove("notice").apply();
        return m;
    }

    static boolean importOffered(Context c) { return prefs(c).getBoolean("import_offered", false); }
    static void setImportOffered(Context c) { prefs(c).edit().putBoolean("import_offered", true).apply(); }
    static boolean askedPermission(Context c) { return prefs(c).getBoolean("asked_perm", false); }
    static void setAskedPermission(Context c) { prefs(c).edit().putBoolean("asked_perm", true).apply(); }
    static boolean smsSkipped(Context c) { return prefs(c).getBoolean("sms_skipped", false); }
    static void setSmsSkipped(Context c) { prefs(c).edit().putBoolean("sms_skipped", true).apply(); }

    // ------------------------------------------------------------ changes the laptop refused

    static void addProblem(Context c, String msg) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("problems", "[]"));
            a.put(msg);
            while (a.length() > 10) a.remove(0);
            prefs(c).edit().putString("problems", a.toString()).apply();
        } catch (JSONException ignored) {
        }
        version++;
    }

    static List<String> problems(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("problems", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        } catch (JSONException ignored) {
        }
        return out;
    }

    static void clearProblems(Context c) {
        prefs(c).edit().remove("problems").apply();
        version++;
    }

    // ------------------------------------------------------------ files

    private static String readFile(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(b, 0, off, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeFile(Context c, String name, String data) {
        File tmp = new File(c.getFilesDir(), name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (Exception e) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(new File(c.getFilesDir(), name));
        version++;
    }

    private static JSONArray readArray(Context c, String name) {
        String s = readFile(c, name);
        if (s == null) return new JSONArray();
        try {
            return new JSONArray(s);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    // ------------------------------------------------------------ finances copy

    static JSONObject state(Context c) {
        synchronized (LOCK) {
            String s = readFile(c, "state.json");
            if (s == null) return null;
            try {
                return new JSONObject(s);
            } catch (JSONException e) {
                return null;
            }
        }
    }

    /** {state, ops} read together, so a save in between can't show a change twice or not at all. */
    static Object[] snapshot(Context c) {
        synchronized (LOCK) {
            return new Object[]{state(c), readArray(c, "ops.json")};
        }
    }

    /**
     * Phone-only mode: writes the new saved copy and drops the changes and shared SMS now in it,
     * all at once. Changes made meanwhile stay queued for the next save.
     */
    static void commit(Context c, JSONObject s, Set<String> opIds, Set<String> smsIds) {
        synchronized (LOCK) {
            writeFile(c, "state.json", s.toString());
            JSONArray a = readArray(c, "ops.json"), keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !opIds.contains(o.optString("op_id"))) keep.put(o);
            }
            writeFile(c, "ops.json", keep.toString());
            JSONArray q = readArray(c, "queue.json"), qk = new JSONArray();
            for (int i = 0; i < q.length(); i++) {
                JSONObject o = q.optJSONObject(i);
                if (o != null && !smsIds.contains(o.optString("id"))) qk.put(o);
            }
            writeFile(c, "queue.json", qk.toString());
        }
    }

    /** "phone" (everything kept on this phone), "laptop", or "" before you've chosen. */
    static String mode(Context c) {
        String m = prefs(c).getString("mode", "");
        return m.isEmpty() && paired(c) ? "laptop" : m;
    }
    static boolean phoneOnly(Context c) { return "phone".equals(mode(c)); }
    static void setMode(Context c, String m) { prefs(c).edit().putString("mode", m).apply(); version++; }

    /** Phone-only mode: replaces your finances with a backup. Shared SMS not read yet are kept. */
    static void restore(Context c, JSONObject s) {
        synchronized (LOCK) {
            writeFile(c, "state.json", s.toString());
            writeFile(c, "ops.json", "[]");
        }
        prefs(c).edit().remove("problems").putString("mode", "phone").apply();
        version++;
    }

    static void saveState(Context c, JSONObject s) {
        synchronized (LOCK) {
            writeFile(c, "state.json", s.toString());
        }
    }

    // ------------------------------------------------------------ changes waiting for the laptop

    static JSONArray ops(Context c) {
        synchronized (LOCK) {
            return readArray(c, "ops.json");
        }
    }

    /** Queues a change. label is a short human description, used if the laptop refuses it. */
    static String addOp(Context c, String kind, JSONObject fields, String label) {
        String id = UUID.randomUUID().toString();
        synchronized (LOCK) {
            JSONArray a = readArray(c, "ops.json");
            try {
                a.put(new JSONObject().put("op_id", id).put("kind", kind).put("fields", fields).put("label", label));
            } catch (JSONException e) {
                return id;
            }
            writeFile(c, "ops.json", a.toString());
        }
        return id;
    }

    /** Changes the fields of a change that hasn't reached the laptop yet (keeps the ones not given). */
    static void updateOp(Context c, String opId, JSONObject fields, String label) {
        synchronized (LOCK) {
            JSONArray a = readArray(c, "ops.json");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || !opId.equals(o.optString("op_id"))) continue;
                try {
                    JSONObject f = o.optJSONObject("fields");
                    if (f == null) f = new JSONObject();
                    for (java.util.Iterator<String> it = fields.keys(); it.hasNext(); ) {
                        String k = it.next();
                        f.put(k, fields.get(k));
                    }
                    o.put("fields", f).put("label", label);
                } catch (JSONException ignored) {
                }
            }
            writeFile(c, "ops.json", a.toString());
        }
    }

    static void removeOps(Context c, Set<String> ids) {
        synchronized (LOCK) {
            JSONArray a = readArray(c, "ops.json"), keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !ids.contains(o.optString("op_id"))) keep.put(o);
            }
            writeFile(c, "ops.json", keep.toString());
        }
    }

    // ------------------------------------------------------------ bank SMS waiting for the laptop

    static JSONArray queue(Context c) {
        synchronized (LOCK) {
            return readArray(c, "queue.json");
        }
    }

    /** Adds a message unless it is already queued. Returns true when added. */
    /** {"k": v, ...} from alternating keys and values. */
    static JSONObject json(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            try {
                o.put((String) kv[i], kv[i + 1] == null ? "" : kv[i + 1]);
            } catch (JSONException ignored) {
            }
        }
        return o;
    }

    static boolean enqueue(Context c, String sender, String body, long received) {
        String id = id(sender, body, received);
        synchronized (LOCK) {
            JSONArray q = readArray(c, "queue.json");
            for (int i = 0; i < q.length(); i++) {
                if (id.equals(q.optJSONObject(i).optString("id"))) return false;
            }
            try {
                q.put(new JSONObject().put("id", id).put("sender", sender)
                        .put("body", body).put("received", received));
            } catch (JSONException e) {
                return false;
            }
            while (q.length() > MAX_QUEUE) q.remove(0);
            writeFile(c, "queue.json", q.toString());
            return true;
        }
    }

    static void removeIds(Context c, Set<String> ids) {
        synchronized (LOCK) {
            JSONArray q = readArray(c, "queue.json"), keep = new JSONArray();
            for (int i = 0; i < q.length(); i++) {
                JSONObject o = q.optJSONObject(i);
                if (o != null && !ids.contains(o.optString("id"))) keep.put(o);
            }
            writeFile(c, "queue.json", keep.toString());
        }
    }

    static String id(String sender, String body, long received) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((sender + "|" + received + "|" + body).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return Long.toString(received) + sender.hashCode() + body.hashCode();
        }
    }
}
