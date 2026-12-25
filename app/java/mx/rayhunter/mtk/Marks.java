// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Antennas and alert moments the user keeps ({@code marks.json} under {@link Store#dir}).
 * Stays on the phone; sharing is optional. No wardriving CSV.
 */
final class Marks {
    static final String CANONICAL = "marks.json";

    private Marks() { }

    static File file(Context c) {
        return new File(Store.dir(c), CANONICAL);
    }

    static synchronized JSONArray list(Context c) throws JSONException {
        return load(c).getJSONArray("items");
    }

    static synchronized boolean isMarked(Context c, String key) throws JSONException {
        JSONObject o = entry(c, key);
        if (o == null) return false;
        if (o.optBoolean("user", false)) return true;
        JSONArray a = o.optJSONArray("alerts");
        return a != null && a.length() > 0;
    }

    static synchronized JSONObject entry(Context c, String key) throws JSONException {
        for (int i = 0; i < list(c).length(); i++) {
            JSONObject o = list(c).getJSONObject(i);
            if (key.equals(o.optString("key"))) return o;
        }
        return null;
    }

    /** User toggles a bookmark on an antenna (key {@code earfcn/pci}). */
    static synchronized void setUserMark(Context c, String key, boolean on, JSONObject cell, String recording)
            throws JSONException, IOException {
        JSONObject doc = load(c);
        JSONArray items = doc.getJSONArray("items");
        int at = index(items, key);
        if (on) {
            JSONObject o = at >= 0 ? items.getJSONObject(at) : new JSONObject().put("key", key);
            o.put("user", true).put("userAt", System.currentTimeMillis());
            if (recording != null && !recording.isEmpty()) o.put("recording", recording);
            if (cell != null) o.put("cell", new JSONObject(cell.toString()));
            if (at < 0) items.put(o); else items.put(at, o);
        } else if (at >= 0) {
            JSONObject o = items.getJSONObject(at);
            JSONArray alertRows = o.optJSONArray("alerts");
            if (alertRows != null && alertRows.length() > 0) {
                o.put("user", false).remove("userAt");
                items.put(at, o);
            } else items = removeAt(items, at);
            doc.put("items", items);
        }
        write(c, doc);
        writeExportSnapshot(c, doc);
    }

    /** Passive POI-style mark when a detector raises a non-informational alert. */
    static synchronized void onAlert(Context c, JSONObject alert, JSONObject cell, String recording,
                                       Double lat, Double lon) throws JSONException, IOException {
        if ("Informational".equals(alert.optString("level"))) return;
        String key = cell.optInt("earfcn") + "/" + cell.optInt("pci");
        JSONObject doc = load(c);
        JSONArray items = doc.getJSONArray("items");
        int at = index(items, key);
        JSONObject o = at >= 0 ? items.getJSONObject(at) : new JSONObject().put("key", key);
        JSONArray alerts = o.optJSONArray("alerts");
        if (alerts == null) alerts = new JSONArray();
        JSONObject row = new JSONObject()
                .put("time", alert.optLong("time", System.currentTimeMillis()))
                .put("level", alert.getString("level"))
                .put("detector", alert.getString("detector"))
                .put("message", alert.optString("message"));
        if (recording != null && !recording.isEmpty()) row.put("recording", recording);
        if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
            row.put("lat", lat).put("lon", lon);
        }
        alerts.put(row);
        o.put("alerts", alerts).put("alertAt", System.currentTimeMillis());
        if (cell != null) o.put("cell", new JSONObject(cell.toString()));
        if (at < 0) items.put(o); else items.put(at, o);
        doc.put("items", items);
        write(c, doc);
        writeExportSnapshot(c, doc);
    }

    static synchronized void remove(Context c, String key) throws JSONException, IOException {
        JSONObject doc = load(c);
        JSONArray items = doc.getJSONArray("items");
        int at = index(items, key);
        if (at < 0) return;
        doc.put("items", removeAt(items, at));
        write(c, doc);
        writeExportSnapshot(c, doc);
    }

    /** Latest export mirror next to recordings; always rewritten when marks change. */
    static File exportMirror(Context c) {
        return new File(Store.dir(c), "marks-export-latest.json");
    }

    private static void writeExportSnapshot(Context c, JSONObject doc) throws IOException {
        byte[] raw = doc.toString().getBytes(StandardCharsets.UTF_8);
        Files.write(file(c).toPath(), raw);
        Files.write(exportMirror(c).toPath(), raw);
    }

    /** Optional dated copy on device (not cache). */
    static synchronized File exportDated(Context c) throws JSONException, IOException {
        JSONObject doc = load(c);
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
        File out = new File(Store.dir(c), "marks-export-" + stamp + ".json");
        byte[] raw = doc.toString().getBytes(StandardCharsets.UTF_8);
        Files.write(out.toPath(), raw);
        writeExportSnapshot(c, doc);
        return out;
    }

    private static JSONObject load(Context c) throws JSONException {
        try {
            return new JSONObject(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new JSONObject().put("version", 1).put("items", new JSONArray());
        }
    }

    private static void write(Context c, JSONObject doc) throws IOException, JSONException {
        File t = new File(Store.dir(c), CANONICAL + ".tmp");
        try (FileOutputStream f = new FileOutputStream(t)) {
            f.write(doc.toString().getBytes(StandardCharsets.UTF_8));
        }
        t.renameTo(file(c));
    }

    private static int index(JSONArray items, String key) throws JSONException {
        for (int i = 0; i < items.length(); i++) if (key.equals(items.getJSONObject(i).optString("key"))) return i;
        return -1;
    }

    private static JSONArray removeAt(JSONArray items, int at) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; i < items.length(); i++) if (i != at) out.put(items.get(i));
        return out;
    }
}