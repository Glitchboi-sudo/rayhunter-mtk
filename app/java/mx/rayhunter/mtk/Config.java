// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.MalformedURLException;
import java.net.URL;

/** The options of Rayhunter's config.toml that make sense on a phone, under the same names. */
final class Config {
    static final int GPS_OFF = 0, GPS_FIXED = 1, GPS_PHONE = 2;
    static final int UI_INVISIBLE = 0, UI_SUBTLE = 1;

    static synchronized JSONObject get(Context c) {
        try {
            JSONObject o = new JSONObject()
                    .put("theme", "system").put("ui_level", UI_INVISIBLE).put("colorblind_mode", false).put("key_input_mode", 0).put("wake_lte_secs", 60)
                    .put("ntfy_url", "").put("enabled_notifications", new JSONArray().put("Warning").put("LowBattery"))
                    .put("auto_check_updates", false)
                    .put("min_space_to_start_recording_mb", 50).put("min_space_to_continue_recording_mb", 20)
                    .put("gps_mode", GPS_OFF).put("gps_fixed_latitude", JSONObject.NULL).put("gps_fixed_longitude", JSONObject.NULL)
                    .put("analyzers", new JSONObject())
                    .put("webdav", new JSONObject().put("url", "").put("username", "").put("password", "")
                            .put("upload_timeout_secs", 300).put("poll_interval_secs", 3600).put("min_age_secs", 86400)
                            .put("delete_on_upload", false));
            JSONObject saved = new JSONObject(c.getSharedPreferences("config", 0).getString("json", "{}"));
            merge(o, saved);
            return o;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void merge(JSONObject into, JSONObject from) throws JSONException {
        for (java.util.Iterator<String> i = from.keys(); i.hasNext(); ) {
            String k = i.next();
            if (k.equals("webdav")) merge(into.getJSONObject(k), from.getJSONObject(k));
            else into.put(k, from.get(k));
        }
    }

    /** Returns what is wrong, or null once saved. */
    static synchronized String save(Context c, JSONObject o) throws JSONException {
        for (String k : new String[]{"min_space_to_start_recording_mb", "min_space_to_continue_recording_mb"})
            if (o.optLong(k, 0) < 1) return "El espacio mínimo debe ser de 1 MB o más";
        long wake = o.optLong("wake_lte_secs", -1);
        if (wake != 0 && wake < 30) return "El intervalo para despertar LTE debe ser 0 o al menos 30 segundos";
        String bad = badUrl(o.optString("ntfy_url"));
        if (bad != null) return "Dirección de ntfy: " + bad;
        JSONObject w = o.getJSONObject("webdav");
        bad = badUrl(w.optString("url"));
        if (bad != null) return "Dirección de WebDAV: " + bad;
        if (w.optLong("upload_timeout_secs", 0) < 1 || w.optLong("upload_timeout_secs") > 3600) return "El límite por archivo va de 1 a 3600 segundos";
        if (w.optLong("poll_interval_secs", 0) < 1) return "El intervalo de WebDAV debe ser de 1 segundo o más";
        if (w.optLong("min_age_secs", -1) < 0) return "La antigüedad mínima no puede ser negativa";
        if (o.optInt("gps_mode") == GPS_FIXED) {
            double lat = o.optDouble("gps_fixed_latitude"), lon = o.optDouble("gps_fixed_longitude");
            if (!o.isNull("gps_fixed_latitude") && !(Math.abs(lat) <= 90)) return "La latitud va de -90 a 90";
            if (!o.isNull("gps_fixed_longitude") && !(Math.abs(lon) <= 180)) return "La longitud va de -180 a 180";
        }
        c.getSharedPreferences("config", 0).edit().putString("json", o.toString()).commit();
        return null;
    }

    private static String badUrl(String s) {
        if (s.isEmpty()) return null;
        try {
            URL u = new URL(s);
            if (!u.getProtocol().matches("https?") || u.getHost().isEmpty()) return "debe empezar con https:// o http://";
            return null;
        } catch (MalformedURLException e) {
            return "no es válida";
        }
    }

    static boolean notifies(JSONObject config, String type) {
        JSONArray a = config.optJSONArray("enabled_notifications");
        for (int i = 0; a != null && i < a.length(); i++) if (type.equals(a.optString(i))) return true;
        return false;
    }

    private Config() { }
}
