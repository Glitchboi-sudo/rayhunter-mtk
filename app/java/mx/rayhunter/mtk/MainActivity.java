// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hosts the interface in assets/ui, which can load nothing but this app's own files. */
public final class MainActivity extends Activity {
    private static final ExecutorService worker = Executors.newFixedThreadPool(2);
    private WebView web;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        HunterService.channels(this);
        SyncJob.schedule(this);
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        web = new WebView(this);
        web.setBackgroundColor(0xff0b0b0c);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        web.loadUrl("file:///android_asset/ui/index.html");
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    @Override protected void onResume() { super.onResume(); web.onResume(); js("App.resume()"); }
    @Override protected void onPause() { js("App.pause()"); web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    @Override public void onBackPressed() {
        web.evaluateJavascript("App.back()", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        HunterService.reconfigure();
        js("App.resume()");
    }

    private void js(String s) { web.evaluateJavascript("window.App&&" + s, null); }

    private final class Bridge {
        /** Every call answers through App.answer(id, ok, value), so the page never blocks. */
        @JavascriptInterface public void call(int id, String method, String arg) {
            worker.execute(() -> {
                String value;
                boolean ok = true;
                try {
                    Object r = run(method, arg);
                    value = r instanceof String ? JSONObject.quote((String) r) : String.valueOf(r);
                } catch (Exception e) {
                    ok = false;
                    value = JSONObject.quote(e.getMessage() == null ? e.toString() : e.getMessage());
                }
                String s = "App.answer(" + id + "," + ok + "," + value + ")";
                runOnUiThread(() -> { if (!isDestroyed()) js(s); });
            });
        }
    }

    private Object run(String method, String arg) throws Exception {
        Activity a = this;
        switch (method) {
            case "state": {
                TelephonyManager t = getSystemService(TelephonyManager.class);
                JSONObject st = HunterService.state(Long.parseLong(arg));
                JSONArray cells = st.getJSONArray("cells");
                for (int i = 0; i < cells.length(); i++) {
                    JSONObject x = cells.getJSONObject(i);
                    String key = x.optInt("earfcn") + "/" + x.optInt("pci");
                    if (Marks.isMarked(a, key)) x.put("marked", true);
                }
                return st.put("operator", t.getNetworkOperatorName()).put("home", HunterService.homePlmn(a));
            }
            case "history": return HunterService.history(arg);
            case "toggle": {
                Intent i = new Intent(a, HunterService.class);
                if (HunterService.active()) stopService(i); else startForegroundService(i);
                return true;
            }
            case "newRecording": return need(HunterService.newRecording());
            case "config": return Config.get(a);
            case "saveConfig": {
                JSONObject old = Config.get(a), now = new JSONObject(arg);
                need(Config.save(a, now));
                SyncJob.schedule(a);
                HunterService.reconfigure();
                // Rayhunter restarts to apply detectors and position; here a new recording is enough.
                boolean again = !old.getJSONObject("analyzers").toString().equals(now.getJSONObject("analyzers").toString())
                        || old.getInt("gps_mode") != now.getInt("gps_mode")
                        || !old.get("gps_fixed_latitude").toString().equals(now.get("gps_fixed_latitude").toString())
                        || !old.get("gps_fixed_longitude").toString().equals(now.get("gps_fixed_longitude").toString());
                return again && HunterService.recordingName() != null && HunterService.newRecording() == null ? "restarted" : "saved";
            }
            case "catalog": return new JSONObject(Native.catalog());
            case "recordings": return Store.list(a, HunterService.recordingName());
            case "marks": return Marks.list(a);
            case "mark": {
                JSONObject o = new JSONObject(arg);
                String key = o.getString("key");
                boolean on = o.getBoolean("on");
                JSONObject cell = HunterService.cellSnapshot(key);
                if (cell.length() == 0 && on) {
                    JSONObject e = Marks.entry(a, key);
                    if (e != null && e.has("cell")) cell = e.getJSONObject("cell");
                }
                Marks.setUserMark(a, key, on, cell.length() > 0 ? cell : null, HunterService.recordingName());
                return true;
            }
            case "removeMark":
                Marks.remove(a, arg);
                return true;
            case "exportMarks": {
                File f = Marks.exportDated(a);
                return new JSONObject().put("name", f.getName()).put("path", f.getAbsolutePath())
                        .put("size", f.length());
            }
            case "shareMark": {
                File f = arg.isEmpty() ? Marks.exportMirror(a) : new File(Store.dir(a), arg);
                if (!f.exists()) throw new IOException("No existe " + f.getName());
                Uri u = CaptureProvider.uri(f);
                Intent i = new Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri(f.getName(), u));
                startActivity(Intent.createChooser(i, null));
                return true;
            }
            case "report": {
                File f = Store.part(a, arg, ".ndjson");
                JSONArray rows = new JSONArray();
                if (f.exists()) for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (rows.length() > 3000) break;
                    try { rows.put(new JSONObject(l)); } catch (JSONException cut) { break; } // still being written
                }
                return rows;
            }
            case "delete": {
                if (arg.equals(HunterService.recordingName())) throw new IOException("Detén la vigilancia antes de borrar esta grabación");
                Store.delete(a, arg);
                return true;
            }
            case "deleteAll":
                for (String n : Store.names(a)) if (!n.equals(HunterService.recordingName())) Store.delete(a, n);
                return true;
            case "reanalyze": {
                if (arg.equals(HunterService.recordingName())) throw new IOException("Esta grabación sigue abierta");
                JSONObject r = new JSONObject(Native.reanalyze(HunterService.homePlmn(a), Config.get(a).getJSONObject("analyzers").toString(),
                        Store.part(a, arg, ".pcap").getPath(), Store.part(a, arg, ".ndjson").getPath()));
                if (r.has("error")) throw new IOException(r.getString("error"));
                Store.update(a, arg, new JSONObject().put("messages", r.getLong("messages")).put("alerts", r.getLong("alerts"))
                        .put("max", HunterService.rank(r.getString("max"))));
                return r;
            }
            case "share": {
                JSONObject o = new JSONObject(arg);
                String name = o.getString("name"), kind = o.getString("kind");
                File f = kind.equals("zip") ? Store.zip(a, name) : Store.part(a, name, kind.equals("pcap") ? ".pcap" : ".ndjson");
                Uri u = CaptureProvider.uri(f);
                Intent i = new Intent(Intent.ACTION_SEND).setType(CaptureProvider.mime(f.getName())).putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri(f.getName(), u));
                startActivity(Intent.createChooser(i, null));
                return true;
            }
            case "testNtfy": {
                String url = Config.get(a).getString("ntfy_url");
                if (url.isEmpty()) throw new IOException("Primero escribe la dirección de ntfy");
                Net.post(url, "Prueba de Rayhunter: las notificaciones funcionan.");
                return true;
            }
            case "upload":
                if (Config.get(a).getJSONObject("webdav").getString("url").isEmpty()) throw new IOException("Primero escribe la dirección de WebDAV");
                return Net.upload(a, true);
            case "checkUpdate": return Net.checkUpdate(a);
            case "system": return system();
            case "log": return Journal.read(a);
            case "permissions": return new JSONObject().put("overlay", Settings.canDrawOverlays(a)).put("location", HunterService.canLocate(a))
                    .put("phone", HunterService.canReadPhone(a));
            case "ask":
                if (arg.equals("overlay")) startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                else if (arg.equals("phone"))
                    runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, 3));
                else runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 2));
                return true;
            case "open": {
                String to;
                switch (arg) {
                    case "docs": to = "https://efforg.github.io/rayhunter/"; break;
                    case "issues": to = "https://github.com/Glitchboi-sudo/rayhunter-mtk/issues"; break;
                    case "donate": to = "https://eff.org/donate-rayhunter"; break;
                    case "release": to = "https://github.com/EFForg/rayhunter/releases/latest"; break;
                    case "wifi": startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); return true;
                    case "date": startActivity(new Intent(Settings.ACTION_DATE_SETTINGS)); return true;
                    default: throw new IOException("Enlace desconocido");
                }
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(to)));
                return true;
            }
            case "copy":
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Rayhunter", arg));
                return true;
            case "bars": {
                boolean light = arg.equals("light");
                runOnUiThread(() -> {
                    int c = light ? 0xfff4efe8 : 0xff0b0b0c;
                    getWindow().setStatusBarColor(c);
                    getWindow().setNavigationBarColor(c);
                    web.setBackgroundColor(c);
                    getWindow().getDecorView().setSystemUiVisibility(light ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
                });
                return true;
            }
            default: throw new IOException("Orden desconocida: " + method);
        }
    }

    private static Object need(String problem) throws IOException {
        if (problem != null) throw new IOException(problem);
        return true;
    }

    private JSONObject system() throws JSONException {
        StatFs s = new StatFs(getFilesDir().getPath());
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        long recordings = 0;
        File[] files = Store.dir(this).listFiles();
        if (files != null) for (File f : files) recordings += f.length();
        String update = getSharedPreferences("update", 0).getString("json", null);
        return new JSONObject().put("diskFree", s.getAvailableBytes()).put("diskTotal", s.getTotalBytes()).put("recordings", recordings)
                .put("memFree", m.availMem).put("memTotal", m.totalMem).put("app", Debug.getPss() * 1024)
                .put("battery", b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1))
                .put("plugged", b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
                .put("temperature", b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
                .put("uptime", SystemClock.elapsedRealtime()).put("model", Build.MANUFACTURER + " " + Build.MODEL).put("android", Build.VERSION.RELEASE)
                .put("update", update == null ? JSONObject.NULL : new JSONObject(update));
    }
}
