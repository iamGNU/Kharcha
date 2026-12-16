package app.fin.sms;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/** Talks to `python3 fin.py serve` on the laptop. Call only from a background thread. */
final class Api {
    static final int DEFAULT_PORT = 8000;
    private static final int BATCH = 100;

    private Api() {}

    static final class Result {
        final int status;
        final JSONObject body;
        Result(int status, JSONObject body) { this.status = status; this.body = body; }
    }

    static String base(String server) {
        String s = server.trim();
        if (s.startsWith("http://")) s = s.substring(7);
        if (s.startsWith("https://")) s = s.substring(8);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (!s.contains(":")) s = s + ":" + DEFAULT_PORT;
        return "http://" + s;
    }

    static Result call(String server, String path, JSONObject payload, String token) throws Exception {
        return call(server, path, payload, token, 4000, 20000);
    }

    static Result call(String server, String path, JSONObject payload, String token,
                       int connectMs, int readMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(base(server) + path).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(false);
        if (token != null && !token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
        if (payload != null) {
            byte[] out = payload.toString().getBytes(StandardCharsets.UTF_8);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(out.length);
            try (OutputStream os = c.getOutputStream()) { os.write(out); }
        }
        int status = c.getResponseCode();
        InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
        String text = "";
        if (in != null) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            in.close();
            text = buf.toString("UTF-8");
        }
        c.disconnect();
        JSONObject body;
        try { body = new JSONObject(text); } catch (Exception e) { body = new JSONObject(); }
        return new Result(status, body);
    }

    /** The finance page's reply at this address, or null when it isn't there. */
    private static JSONObject ping(String server, int timeoutMs) {
        try {
            Result r = call(server, "/api/ping", null, null, timeoutMs, timeoutMs * 2);
            return r.status == 200 && "fin".equals(r.body.optString("app")) ? r.body : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isFinServer(String server, int timeoutMs) { return ping(server, timeoutMs) != null; }

    /** First three parts of this phone's Wi-Fi address, e.g. "192.168.29.", or null (also on mobile data). */
    private static String localPrefix(Context ctx) {
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        Network n = cm.getActiveNetwork();
        NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        if (nc == null || !(nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        LinkProperties lp = cm.getLinkProperties(n);
        if (lp == null) return null;
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (la.getAddress() instanceof Inet4Address && !la.getAddress().isLoopbackAddress()) {
                String ip = la.getAddress().getHostAddress();
                return ip.substring(0, ip.lastIndexOf('.') + 1);
            }
        }
        return null;
    }

    /** Looks for the finance page on this Wi-Fi. Returns "ip:port" or null. Takes a few seconds. */
    static String findLaptop(Context ctx) {
        String saved = Store.server(ctx);
        if (!saved.isEmpty() && isFinServer(saved, 1500)) return saved;
        return scan(ctx, "");
    }

    /**
     * Looks for the paired laptop on this Wi-Fi after the router gave it a new address.
     * Only the same laptop (same server id) counts. Returns "ip:port" or null.
     */
    static String findMoved(Context ctx) {
        String id = Store.serverId(ctx);
        return id.isEmpty() ? null : scan(ctx, id);
    }

    /** Tries every address on this Wi-Fi. id: accept only that laptop, or any finance page when empty. */
    private static String scan(Context ctx, String id) {
        String prefix = localPrefix(ctx);
        if (prefix == null) return null;
        AtomicReference<String> found = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (int i = 1; i < 255; i++) {
            final String host = prefix + i + ":" + DEFAULT_PORT;
            pool.execute(() -> {
                if (found.get() != null) return;
                JSONObject p = ping(host, 600);
                if (p != null && (id.isEmpty() || id.equals(p.optString("server_id")))) {
                    found.compareAndSet(null, host);
                }
            });
        }
        pool.shutdown();
        long deadline = System.currentTimeMillis() + 15000;
        try {
            while (!pool.isTerminated() && found.get() == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        pool.shutdownNow();
        return found.get();
    }

    /** Returns null on success, or a message to show. */
    static String pair(Context ctx, String server, String pin, String device) {
        try {
            Result ping = call(server, "/api/ping", null, null);
            if (ping.status != 200 || !"fin".equals(ping.body.optString("app"))) {
                return "That address isn't your finance page.";
            }
            Result r = call(server, "/api/pair", new JSONObject().put("pin", pin).put("device", device), null);
            if (r.status != 200) return r.body.optString("error", "Couldn't connect (" + r.status + ").");
            Store.savePairing(ctx, server.trim(), r.body.getString("token"), r.body.optString("server_id"));
            return null;
        } catch (Exception e) {
            return "Couldn't reach " + server.trim() + ".";
        }
    }

    /**
     * Points this phone at its laptop's new address without disconnecting, so changes waiting
     * on the phone are kept. Returns null on success, or a message to show.
     */
    static String moveTo(Context ctx, String server) {
        String s = server.trim();
        JSONObject p = ping(s, 4000);
        if (p == null) return "Couldn't reach " + s + ". Check that fin.py serve is running.";
        String expected = Store.serverId(ctx);
        if (!expected.isEmpty() && !expected.equals(p.optString("server_id"))) {
            return "That's a different laptop's finance page.";
        }
        Store.setServer(ctx, s);
        return null;
    }

    private static boolean unpaired(Context ctx, Result r) {
        if (r.status != 401) return false;
        Store.forget(ctx);
        Store.setNotice(ctx, "Your laptop no longer recognises this phone. Connect again.");
        return true;
    }

    static boolean sync(Context ctx) { return sync(ctx, false, false); }

    static boolean sync(Context ctx, boolean quick) { return sync(ctx, quick, false); }

    /**
     * Sends queued bank SMS and changes, then fetches a fresh copy of your finances.
     * Returns true when it reached the laptop. quick: give up sooner when the laptop isn't around.
     * look: if the laptop isn't at its saved address, search this Wi-Fi for it (only when the person
     * asked to sync, so the app never sweeps other networks on its own).
     */
    static synchronized boolean sync(Context ctx, boolean quick, boolean look) {
        if (!Store.paired(ctx)) return false;
        String server = Store.server(ctx), token = Store.token(ctx);
        int connect = quick ? 2500 : 4000;
        try {
            // Make sure this is our laptop and not another device with the same address on another Wi-Fi.
            JSONObject ping = ping(server, connect);
            String expected = Store.serverId(ctx);
            if (ping == null || (!expected.isEmpty() && !expected.equals(ping.optString("server_id")))) {
                String moved = look ? findMoved(ctx) : null;
                if (moved == null) {
                    Store.syncResult(ctx, false);
                    return false;
                }
                server = moved;                 // same laptop, new address from the router
                Store.setServer(ctx, moved);
            }
            // 1. bank SMS
            while (Store.queue(ctx).length() > 0) {
                JSONArray q = Store.queue(ctx);
                JSONArray batch = new JSONArray();
                for (int i = 0; i < Math.min(BATCH, q.length()); i++) batch.put(q.get(i));
                Result r = call(server, "/api/sms", new JSONObject().put("messages", batch), token);
                if (unpaired(ctx, r)) return false;
                if (r.status != 200) {
                    Store.syncResult(ctx, false);
                    return false;
                }
                JSONArray acc = r.body.optJSONArray("accepted");
                Set<String> ids = new HashSet<>();
                if (acc != null) for (int i = 0; i < acc.length(); i++) ids.add(acc.optString(i));
                if (ids.isEmpty()) break;
                Store.removeIds(ctx, ids);
            }
            // 2. changes made on the phone, in the order they were made
            JSONArray ops = Store.ops(ctx);
            if (ops.length() > 0) {
                Map<String, String> labels = new HashMap<>();
                for (int i = 0; i < ops.length(); i++) {
                    JSONObject o = ops.getJSONObject(i);
                    labels.put(o.optString("op_id"), o.optString("label"));
                }
                Result r = call(server, "/api/ops", new JSONObject().put("ops", ops), token, connect, 60000);
                if (unpaired(ctx, r)) return false;
                if (r.status != 200) {
                    Store.syncResult(ctx, false);
                    return false;
                }
                JSONArray res = r.body.optJSONArray("results");
                Set<String> done = new HashSet<>();
                if (res != null) {
                    for (int i = 0; i < res.length(); i++) {
                        JSONObject o = res.getJSONObject(i);
                        String id = o.optString("op_id");
                        done.add(id);
                        if (!o.optBoolean("ok")) {
                            String label = labels.get(id);
                            Store.addProblem(ctx, (label == null || label.isEmpty() ? "" : label + ": ")
                                    + o.optString("message"));
                        }
                    }
                }
                Store.removeOps(ctx, done);
            }
            // 3. fresh copy of everything
            Result st = call(server, "/api/state", null, token, connect, 30000);
            if (unpaired(ctx, st)) return false;
            if (st.status != 200 || !st.body.has("transactions")) {
                Store.syncResult(ctx, false);
                return false;
            }
            Store.saveState(ctx, st.body);
            JSONArray inbox = st.body.optJSONArray("inbox");
            Store.setPendingOnLaptop(ctx, inbox == null ? 0 : inbox.length());
            Store.syncResult(ctx, true);
            return true;
        } catch (Exception e) {
            Store.syncResult(ctx, false);
            return false;
        }
    }
}
