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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A recording is NAME.pcap (messages), NAME.ndjson (Rayhunter report), NAME-gps.ndjson (optional
 * positions) and NAME.json (this app's summary: start, stop, messages, alerts, max, uploaded).
 */
final class Store {
    static final String[] PARTS = {".pcap", ".ndjson", "-gps.ndjson"};

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "captures");
        d.mkdirs();
        return d;
    }

    static File part(Context c, String name, String suffix) {
        if (!name.matches("[0-9_-]+")) throw new IllegalArgumentException("nombre");
        return new File(dir(c), name + suffix);
    }

    static List<String> names(Context c) {
        List<String> out = new ArrayList<>();
        String[] f = dir(c).list((d, n) -> n.endsWith(".pcap"));
        if (f != null) for (String n : f) out.add(n.substring(0, n.length() - 5));
        Collections.sort(out, Collections.reverseOrder());
        return out;
    }

    static synchronized JSONObject summary(Context c, String name) {
        try { return new JSONObject(new String(Files.readAllBytes(part(c, name, ".json").toPath()), StandardCharsets.UTF_8)); }
        catch (IOException | JSONException e) { return new JSONObject(); }
    }

    static synchronized void update(Context c, String name, JSONObject changes) {
        try {
            if (!part(c, name, ".pcap").exists()) return; // deleted meanwhile
            JSONObject o = summary(c, name);
            for (java.util.Iterator<String> i = changes.keys(); i.hasNext(); ) { String k = i.next(); o.put(k, changes.get(k)); }
            File t = part(c, name, ".json.tmp");
            try (FileOutputStream f = new FileOutputStream(t)) { f.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            t.renameTo(part(c, name, ".json"));
        } catch (IOException | JSONException e) {
            Journal.add(c, "No se guardó el resumen de " + name + ": " + e.getMessage());
        }
    }

    static JSONArray list(Context c, String live) throws JSONException {
        JSONArray a = new JSONArray();
        for (String n : names(c)) {
            JSONObject o = summary(c, n);
            long size = 0;
            for (String p : PARTS) size += part(c, n, p).length();
            if (!o.has("stop") && !n.equals(live)) o.put("stop", part(c, n, ".pcap").lastModified());
            a.put(o.put("name", n).put("size", size).put("live", n.equals(live))
                    .put("report", part(c, n, ".ndjson").exists()).put("gps", part(c, n, "-gps.ndjson").exists()));
        }
        return a;
    }

    static synchronized void delete(Context c, String name) {
        for (String p : PARTS) part(c, name, p).delete();
        part(c, name, ".json").delete();
    }

    static File zip(Context c, String name) throws IOException {
        if (!name.matches("[0-9_-]+")) throw new IllegalArgumentException("nombre");
        File out = new File(c.getCacheDir(), name + ".zip");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (String p : PARTS) {
                File f = part(c, name, p);
                if (!f.exists()) continue;
                z.putNextEntry(new ZipEntry(f.getName()));
                Files.copy(f.toPath(), z);
                z.closeEntry();
            }
        }
        return out;
    }

    private Store() { }
}
