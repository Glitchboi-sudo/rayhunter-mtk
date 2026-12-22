// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.content.Context;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Everything that leaves the phone. Nothing here runs unless the user configured it. */
final class Net {
    private static final String RELEASES = "https://api.github.com/repos/EFForg/rayhunter/releases/latest";
    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    /** Latest unsent message by type, so an outage never piles up old alerts. */
    private static final Map<String, String> pending = new HashMap<>();

    static void ntfy(Context c, String type, String text) {
        JSONObject cfg = Config.get(c);
        if (cfg.optString("ntfy_url").isEmpty() || !Config.notifies(cfg, type)) return;
        boolean queued;
        synchronized (pending) { queued = pending.put(type, text) != null; }
        if (!queued) worker.execute(() -> attempt(c, type, 1));
    }

    private static void attempt(Context c, String type, int tries) {
        String url = Config.get(c).optString("ntfy_url"), text;
        synchronized (pending) { text = pending.get(type); }
        if (url.isEmpty() || text == null) { synchronized (pending) { pending.remove(type); } return; }
        try {
            post(url, text);
            boolean newer;
            synchronized (pending) { newer = !pending.remove(type, text); }
            if (newer) worker.execute(() -> attempt(c, type, 1));
        } catch (IOException e) {
            if (tries == 1) Journal.add(c, "ntfy falló, se reintentará: " + e.getMessage());
            worker.schedule(() -> attempt(c, type, tries + 1), 1L << Math.min(tries, 8), TimeUnit.SECONDS);
        }
    }

    static void post(String url, String text) throws IOException {
        HttpURLConnection h = open(url, "POST", 10);
        h.setDoOutput(true);
        try (OutputStream o = h.getOutputStream()) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
        finish(h);
    }

    /** Uploads finished recordings that are old enough. Returns how many went up. */
    static synchronized int upload(Context c, boolean ignoreAge) throws IOException, JSONException {
        JSONObject w = Config.get(c).getJSONObject("webdav");
        String base = w.getString("url");
        if (base.isEmpty()) return 0;
        if (!base.endsWith("/")) base += "/";
        int done = 0;
        String live = HunterService.recordingName();
        for (String n : Store.names(c)) {
            JSONObject s = Store.summary(c, n);
            long stop = s.optLong("stop", Store.part(c, n, ".pcap").lastModified());
            if (n.equals(live) || s.has("uploaded")) continue;
            if (!ignoreAge && System.currentTimeMillis() - stop < w.getLong("min_age_secs") * 1000) continue;
            for (String p : Store.PARTS) {
                File f = Store.part(c, n, p);
                if (!f.exists()) continue;
                HttpURLConnection h = open(base + f.getName(), "PUT", w.getInt("upload_timeout_secs"));
                String user = w.getString("username");
                if (!user.isEmpty()) h.setRequestProperty("Authorization", "Basic " + Base64.encodeToString(
                        (user + ":" + w.getString("password")).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
                h.setDoOutput(true);
                h.setFixedLengthStreamingMode(f.length());
                h.setRequestProperty("Content-Type", CaptureProvider.mime(f.getName()));
                try (OutputStream o = h.getOutputStream()) { Files.copy(f.toPath(), o); }
                finish(h);
            }
            done++;
            if (w.getBoolean("delete_on_upload")) Store.delete(c, n);
            else Store.update(c, n, new JSONObject().put("uploaded", System.currentTimeMillis()));
            Journal.add(c, "Subida a WebDAV: " + n);
        }
        return done;
    }

    /** Asks GitHub for the latest Rayhunter release and remembers the answer. */
    static JSONObject checkUpdate(Context c) throws IOException, JSONException {
        HttpURLConnection h = open(RELEASES, "GET", 10);
        h.setRequestProperty("Accept", "application/vnd.github+json");
        JSONObject r = new JSONObject(finish(h));
        String latest = r.getString("tag_name").trim().replaceFirst("^v", "");
        String mine = new JSONObject(Native.catalog()).getJSONObject("rayhunter").getString("rayhunter_version");
        JSONObject o = new JSONObject().put("current", mine).put("latest", latest)
                .put("newer", newer(latest, mine)).put("checked", System.currentTimeMillis());
        c.getSharedPreferences("update", 0).edit().putString("json", o.toString()).apply();
        return o;
    }

    static boolean newer(String a, String b) {
        if (!a.matches("\\d+\\.\\d+\\.\\d+") || !b.matches("\\d+\\.\\d+\\.\\d+")) return false;
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int d = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (d != 0) return d > 0;
        }
        return false;
    }

    private static HttpURLConnection open(String url, String method, int seconds) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(Math.min(seconds, 30) * 1000);
        h.setReadTimeout(seconds * 1000);
        h.setInstanceFollowRedirects(method.equals("GET"));
        h.setRequestProperty("User-Agent", "rayhunter-mtk");
        return h;
    }

    private static String finish(HttpURLConnection h) throws IOException {
        try {
            int code = h.getResponseCode();
            if (code / 100 != 2) throw new IOException("el servidor respondió " + code);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0 && o.size() < 1 << 20; ) o.write(b, 0, n);
            }
            return o.toString("UTF-8");
        } finally { h.disconnect(); }
    }

    private Net() { }
}
