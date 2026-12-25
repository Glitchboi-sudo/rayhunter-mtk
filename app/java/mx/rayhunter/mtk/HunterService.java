// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.CellSignalStrengthLte;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Owns a listening session: reads the root bridge, runs the detectors, records and raises alerts. */
public final class HunterService extends Service {
    enum Phase { OFF, STARTING, LISTENING, NEEDS_BRIDGE, FAILED }

    private static final String CH_STATE = "state", CH_QUIET = "quiet", CH_ALERT = "alert";
    private static final int MAX_RECENT = 80, MAX_ALERTS = 200, MAX_CELLS = 40, MAX_HISTORY = 240, LOW_BATTERY = 10;

    /** What the screen shows about the current recording. Guarded by the class lock. */
    private static Phase phase = Phase.OFF;
    private static String detail = "", recording;
    private static long messages, undecoded, startedAt, lastMessageAt, seq;
    private static int worst, signal = Integer.MIN_VALUE;
    private static JSONObject cell = new JSONObject();
    private static final Map<String, JSONObject> cells = new LinkedHashMap<>();
    /** Signal over time by antenna: pairs of milliseconds and dBm. */
    private static final Map<String, ArrayDeque<long[]>> history = new HashMap<>();
    private static final ArrayDeque<JSONObject> alerts = new ArrayDeque<>(), recent = new ArrayDeque<>();
    private static Double lastLat, lastLon;
    private static HunterService live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object recorder = new Object(); // guards handle and the open recording
    private long handle;
    private volatile boolean running;
    private volatile LocalSocket socket;
    private PowerManager.WakeLock wake;
    private View line;
    private boolean lowBattery, batterySeen;
    private long lastScreen;
    private LocationListener gps;
    private volatile Network mobile;
    private long lastWake;

    // ---- state for the screen

    static synchronized String recordingName() { return recording; }
    static synchronized boolean active() { return phase == Phase.LISTENING || phase == Phase.STARTING; }

    static synchronized JSONObject state(long after) throws JSONException {
        JSONArray r = new JSONArray(), a = new JSONArray(), c = new JSONArray();
        for (JSONObject m : recent) if (m.getLong("seq") > after) r.put(m);
        for (JSONObject x : alerts) a.put(x);
        for (JSONObject x : cells.values()) c.put(x);
        return new JSONObject().put("phase", phase.name()).put("detail", detail).put("recording", recording == null ? "" : recording)
                .put("messages", messages).put("undecoded", undecoded).put("startedAt", startedAt).put("lastMessageAt", lastMessageAt)
                .put("worst", worst).put("signal", signal == Integer.MIN_VALUE ? JSONObject.NULL : signal)
                .put("cell", new JSONObject(cell.toString())).put("cells", c).put("alerts", a).put("recent", r).put("seq", seq);
    }

    static synchronized JSONObject cellSnapshot(String key) throws JSONException {
        JSONObject c = cells.get(key);
        return c == null ? new JSONObject() : new JSONObject(c.toString());
    }

    static synchronized JSONArray history(String key) {
        JSONArray a = new JSONArray();
        ArrayDeque<long[]> h = history.get(key);
        if (h != null) for (long[] p : h) a.put(new JSONArray(java.util.Arrays.asList(p[0], p[1])));
        return a;
    }

    /** Closes the current recording and starts another one, as EFF's "start recording" does. */
    static String newRecording() {
        HunterService s = live;
        if (s == null || !s.running || recordingName() == null) return "No se está grabando";
        try { s.openRecording(); return null; } catch (IOException e) { s.fail(e.getMessage()); return e.getMessage(); }
    }

    /** Applies changed settings to a running session. */
    static void reconfigure() {
        HunterService s = live;
        if (s != null) s.main.post(() -> { if (s.running) { s.startGps(); s.foreground(); s.paint(); } });
    }

    // ---- lifecycle

    @Override public IBinder onBind(Intent i) { return null; }

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_STATE, "Vigilancia activa", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_QUIET, "Vigilancia activa (discreta)", NotificationManager.IMPORTANCE_MIN));
        nm.createNotificationChannel(new NotificationChannel(CH_ALERT, "Alertas", NotificationManager.IMPORTANCE_HIGH));
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        live = this;
        channels(this);
        foreground();
        if (running) return START_STICKY;
        running = true;
        synchronized (HunterService.class) { reset(); startedAt = System.currentTimeMillis(); cells.clear(); history.clear(); cell = new JSONObject(); }
        set(Phase.STARTING, "Conectando con el puente root");
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rayhunter:listen");
        wake.acquire();
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(events, f);
        startGps();
        getSystemService(ConnectivityManager.class).requestNetwork(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), mobileWatch);
        main.postDelayed(everyFiveSeconds, 1000);
        new Thread(this::listen, "rayhunter").start();
        return START_STICKY; // Android restarts the watch if it ever kills the app for memory
    }

    @Override public void onDestroy() {
        running = false;
        live = null;
        closeSocket();
        main.removeCallbacksAndMessages(null);
        try { unregisterReceiver(events); } catch (IllegalArgumentException ignored) { }
        try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(mobileWatch); } catch (IllegalArgumentException ignored) { }
        stopGps();
        if (line != null) { getSystemService(WindowManager.class).removeViewImmediate(line); line = null; }
        if (wake != null && wake.isHeld()) wake.release();
        synchronized (HunterService.class) { if (active()) { phase = Phase.OFF; detail = ""; } }
    }

    private static void reset() {
        messages = undecoded = lastMessageAt = 0;
        worst = 0;
        alerts.clear();
    }

    private void foreground() {
        int type = 0;
        if (Build.VERSION.SDK_INT >= 34) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        boolean gpsToo = Config.get(this).optInt("gps_mode") == Config.GPS_PHONE && canLocate(this);
        try {
            startForeground(1, note(), gpsToo ? type | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : type);
        } catch (RuntimeException e) { // a restart in the background may not claim location
            Journal.add(this, "Sin GPS en segundo plano: " + e.getMessage());
            startForeground(1, note(), type);
        }
    }

    private final Runnable everyFiveSeconds = new Runnable() {
        @Override public void run() {
            TelephonyManager t = getSystemService(TelephonyManager.class);
            SignalStrength s = t.getSignalStrength();
            CellSignalStrengthLte lte = null;
            if (s != null) for (CellSignalStrengthLte l : s.getCellSignalStrengths(CellSignalStrengthLte.class))
                if (l.getRsrp() != Integer.MAX_VALUE) lte = l;
            synchronized (HunterService.class) {
                signal = lte == null ? Integer.MIN_VALUE : lte.getRsrp();
                try {
                    if (cell.has("pci") && phase == Phase.LISTENING) measured(lte, t.getNetworkOperatorName());
                    if (phase == Phase.LISTENING && canReadPhone(HunterService.this))
                        CellEnrich.merge(t, cells, System.currentTimeMillis());
                } catch (JSONException e) { throw new IllegalStateException(e); }
            }
            wakeLte();
            synchronized (recorder) { if (handle != 0) save(false); } // keeps the summary right if we get killed
            if (recordingName() != null && freeMb() < Config.get(HunterService.this).optLong("min_space_to_continue_recording_mb"))
                fail("Queda poco espacio libre; la grabación se detuvo");
            else main.postDelayed(this, 5000);
        }
    };

    private final ConnectivityManager.NetworkCallback mobileWatch = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { mobile = n; }
        @Override public void onLost(Network n) { if (n.equals(mobile)) mobile = null; }
    };

    /**
     * On Wi-Fi the modem sleeps and exchanges nothing with the antenna, so there is nothing to analyze.
     * After a quiet spell, one uncached DNS query over mobile data makes it connect again.
     */
    private void wakeLte() {
        long every = Config.get(this).optLong("wake_lte_secs") * 1000, now = SystemClock.elapsedRealtime(), quiet;
        synchronized (HunterService.class) {
            if (phase != Phase.LISTENING) return;
            quiet = System.currentTimeMillis() - lastMessageAt;
        }
        Network n = mobile;
        if (every == 0 || n == null || quiet < every || lastWake != 0 && now - lastWake < every) return;
        lastWake = now;
        DnsResolver.getInstance().rawQuery(n, "example.com", DnsResolver.CLASS_IN, DnsResolver.TYPE_A,
                DnsResolver.FLAG_NO_CACHE_LOOKUP | DnsResolver.FLAG_NO_CACHE_STORE, Runnable::run, null, new DnsResolver.Callback<byte[]>() {
                    @Override public void onAnswer(byte[] a, int code) { }
                    @Override public void onError(DnsResolver.DnsException e) { } // the attempt alone wakes the modem
                });
    }

    /** Adds what Android knows to the antenna in use. Values the modem does not report are left out. */
    private static void measured(CellSignalStrengthLte l, String operator) throws JSONException {
        cell.put("served", cell.optLong("served") + 5000);
        if (!operator.isEmpty()) cell.put("operator", operator);
        if (l == null) return;
        int dbm = l.getRsrp();
        cell.put("signal", dbm).put("best", Math.max(dbm, cell.optInt("best", -999))).put("lowest", Math.min(dbm, cell.optInt("lowest", 0)));
        String[] names = {"rsrq", "sinr", "cqi", "advance"};
        int[] values = {l.getRsrq(), l.getRssnr(), l.getCqi(), l.getTimingAdvance()};
        for (int i = 0; i < names.length; i++) {
            // This modem answers a constant 0 for the last two, which would read as "0 metres away".
            if (values[i] == Integer.MAX_VALUE || i > 1 && values[i] == 0) cell.remove(names[i]); else cell.put(names[i], values[i]);
        }
        ArrayDeque<long[]> h = history.computeIfAbsent(key(cell), k -> new ArrayDeque<>());
        h.addLast(new long[]{System.currentTimeMillis(), dbm});
        if (h.size() > MAX_HISTORY) h.removeFirst();
    }

    private static String key(JSONObject c) { return c.optInt("earfcn") + "/" + c.optInt("pci"); }

    private long freeMb() { return new StatFs(getFilesDir().getPath()).getAvailableBytes() >> 20; }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) {
                int pct = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                boolean plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                if (pct > LOW_BATTERY + 5 || plugged) lowBattery = false;
                else if (pct <= LOW_BATTERY && !lowBattery) {
                    lowBattery = true; // like the EFF daemon, stay quiet if it was already low at the start
                    if (batterySeen) Net.ntfy(HunterService.this, "LowBattery", "Rayhunter: batería al " + pct + " %");
                }
                batterySeen = true;
                return;
            }
            // Two presses of the power key show up as two screen changes in a row.
            long now = SystemClock.elapsedRealtime();
            boolean twice = now - lastScreen < 1200;
            lastScreen = twice ? 0 : now;
            if (twice && Config.get(c).optInt("key_input_mode") == 1 && newRecording() == null)
                Journal.add(c, "Grabación nueva con el botón de encendido");
        }
    };

    // ---- bridge

    private void closeSocket() {
        LocalSocket s = socket;
        if (s == null) return;
        // shutdown wakes the blocked read; close alone would not
        try { s.shutdownInput(); s.shutdownOutput(); } catch (IOException ignored) { }
        try { s.close(); } catch (IOException ignored) { }
    }

    private boolean connect() {
        LocalSocket s = new LocalSocket();
        try {
            s.connect(new LocalSocketAddress(RootBridge.SOCKET));
            socket = s;
            return true;
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) { }
            return false;
        }
    }

    private boolean connectOrLaunch() throws InterruptedException {
        if (connect()) return true;
        String cmd = "CLASSPATH=" + getPackageCodePath() + " setsid app_process /system/bin "
                + "--nice-name=rayhunter-bridge mx.rayhunter.mtk.RootBridge daemon </dev/null >/dev/null 2>&1 &";
        try { // works with Magisk or KernelSU, which prompt the user
            new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start().getOutputStream().close();
        } catch (IOException noSu) {
            return false;
        }
        for (int i = 0; i < 60 && running; i++) {
            Thread.sleep(250);
            if (connect()) return true;
        }
        return false;
    }

    private void listen() {
        try {
            if (!connectOrLaunch()) {
                if (running) set(Phase.NEEDS_BRIDGE, "El puente root no está en marcha");
                return;
            }
            long need = Config.get(this).optLong("min_space_to_start_recording_mb");
            if (freeMb() < need) throw new IOException("Hacen falta " + need + " MB libres para grabar");
            openRecording();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            while (running) {
                int n = in.readInt();
                if (n < 1 || n > 1 << 20) throw new IOException("Datos corruptos del puente");
                byte[] f = new byte[n];
                in.readFully(f);
                if (f[0] == RootBridge.MESSAGE) { message(f); continue; }
                String text = new String(f, 1, n - 1, StandardCharsets.UTF_8);
                if (f[0] == RootBridge.ERROR) throw new IOException(text);
                set(f[0] == RootBridge.READY ? Phase.LISTENING : Phase.STARTING, text);
            }
        } catch (IOException | InterruptedException | JSONException | LinkageError e) {
            fail(e instanceof java.io.EOFException ? "El puente root se cerró" : String.valueOf(e.getMessage()));
        } finally {
            closeRecording();
            closeSocket();
            stopSelf();
        }
    }

    /** Ends the session because of a problem, and says so: silence must never look like safety. */
    private void fail(String why) {
        if (!running) return;
        set(Phase.FAILED, why);
        running = false;
        raise(this, 2, "La vigilancia se detuvo", why);
        closeSocket();
    }

    // ---- recording

    private void openRecording() throws IOException {
        synchronized (recorder) {
            closeRecording();
            JSONObject cfg = Config.get(this);
            String name = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
            while (Store.part(this, name, ".pcap").exists()) name += "-2";
            String base = new File(Store.dir(this), name).getPath();
            handle = Native.open(homePlmn(this), cfg.optJSONObject("analyzers").toString(), base);
            if (handle == 0) throw new IOException("No se pudo crear la grabación");
            synchronized (HunterService.class) { reset(); recording = name; startedAt = System.currentTimeMillis(); }
            save(false);
            if (cfg.optInt("gps_mode") == Config.GPS_FIXED)
                position(cfg.optDouble("gps_fixed_latitude"), cfg.optDouble("gps_fixed_longitude"));
            Journal.add(this, "Grabación nueva: " + name);
        }
    }

    private void closeRecording() {
        synchronized (recorder) {
            if (handle == 0) return;
            Native.close(handle);
            handle = 0;
            save(true);
            Journal.add(this, "Grabación cerrada: " + recordingName());
            synchronized (HunterService.class) { recording = null; }
        }
    }

    private void save(boolean stopped) {
        try {
            JSONObject o = new JSONObject();
            String name;
            synchronized (HunterService.class) {
                name = recording;
                o.put("start", startedAt).put("messages", messages).put("alerts", alerts.size()).put("max", worst);
            }
            if (stopped) o.put("stop", System.currentTimeMillis());
            Store.update(this, name, o);
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private void message(byte[] f) throws JSONException, IOException {
        ByteBuffer b = ByteBuffer.wrap(f);
        b.get();
        long ms = b.getLong();
        int channel = b.getInt(), trace = b.getInt(), freq = b.getInt(), pci = b.getInt();
        byte[] payload = new byte[b.remaining()];
        b.get(payload);
        List<JSONObject> raised = new ArrayList<>();
        boolean first;
        synchronized (recorder) {
            if (handle == 0) return;
            JSONObject r = new JSONObject(Native.process(handle, ms, channel, trace, freq, payload));
            if (!r.isNull("write_error")) throw new IOException("No se pudo guardar: " + r.getString("write_error"));
            synchronized (HunterService.class) {
                first = messages++ == 0;
                lastMessageAt = ms;
                if (!r.isNull("skipped")) undecoded++;
                if (freq >= 0) seen(ms, freq, pci, r.optJSONObject("cell"));
                JSONObject m = new JSONObject().put("seq", ++seq).put("time", ms).put("up", r.optBoolean("uplink"))
                        .put("channel", r.optString("channel", "?")).put("size", payload.length).put("skipped", !r.isNull("skipped"));
                JSONArray ev = r.optJSONArray("events");
                for (int i = 0; ev != null && i < ev.length(); i++) {
                    JSONObject e = ev.getJSONObject(i);
                    if (e.getString("level").equals("Informational")) { m.put("info", e.getString("message")); continue; }
                    e.put("time", ms).put("earfcn", cell.optInt("earfcn", -1)).put("pci", cell.optInt("pci", -1)).put("cid", cell.optLong("cid", -1));
                    alerts.addFirst(e);
                    if (alerts.size() > MAX_ALERTS) alerts.removeLast();
                    worst = Math.max(worst, rank(e.getString("level")));
                    m.put("level", e.getString("level"));
                    raised.add(e);
                }
                recent.addLast(m);
                if (recent.size() > MAX_RECENT) recent.removeFirst();
            }
            if (!raised.isEmpty()) save(false);
        }
        for (JSONObject e : raised) {
            String title = "Alerta " + level(e.getString("level")) + ": " + e.getString("detector");
            raise(this, 3, title, e.getString("message"));
            Net.ntfy(this, "Warning", title + "\n" + e.getString("message"));
            try {
                synchronized (HunterService.class) {
                    Marks.onAlert(this, e, cell, recording, lastLat, lastLon);
                }
            } catch (IOException | JSONException ex) {
                Journal.add(this, "Marcado: " + ex.getMessage());
            }
        }
        if (first || !raised.isEmpty()) main.post(this::paint);
    }

    private static void seen(long ms, int freq, int pci, JSONObject said) throws JSONException {
        String key = freq + "/" + pci;
        JSONObject c = cells.remove(key);
        if (c == null) c = new JSONObject().put("earfcn", freq).put("pci", pci).put("first", ms);
        if (c != cell) c.put("visits", c.optInt("visits") + 1);
        c.put("messages", c.optInt("messages") + 1);
        if (said != null) {
            JSONObject facts = said.optJSONObject("facts");
            if (facts != null) for (java.util.Iterator<String> i = facts.keys(); i.hasNext(); ) { String k = i.next(); c.put(k, facts.get(k)); }
            String count = said.optString("bump");
            if (!count.isEmpty()) c.put(count, c.optInt(count) + 1);
            if (said.has("neighbors")) c.put("neighbors", said.get("neighbors")).put("neighborsAt", ms);
        }
        cells.put(key, c.put("last", ms)); // most recent at the end
        if (cells.size() > MAX_CELLS) {
            String oldest = cells.keySet().iterator().next();
            cells.remove(oldest);
            history.remove(oldest);
        }
        cell = c;
    }

    static int rank(String level) { return level.equals("High") ? 3 : level.equals("Medium") ? 2 : level.equals("Low") ? 1 : 0; }
    static String level(String l) { return l.equals("High") ? "alta" : l.equals("Medium") ? "media" : "baja"; }

    /** "MCC-MNC" of the SIM: lets a detector tell the home network from roaming. */
    static String homePlmn(Context c) {
        String op = c.getSystemService(TelephonyManager.class).getSimOperator();
        return op != null && op.length() >= 5 ? op.substring(0, 3) + "-" + op.substring(3) : "";
    }

    // ---- position

    static boolean canLocate(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canReadPhone(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    private void startGps() {
        stopGps();
        if (Config.get(this).optInt("gps_mode") != Config.GPS_PHONE || !canLocate(this)) return;
        LocationManager lm = getSystemService(LocationManager.class);
        if (!lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) { Journal.add(this, "El teléfono no tiene GPS"); return; }
        gps = new LocationListener() {
            @Override public void onLocationChanged(Location l) { position(l.getLatitude(), l.getLongitude()); }
            @Override public void onStatusChanged(String p, int s, Bundle b) { }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { }
        };
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000, 5, gps, Looper.getMainLooper());
    }

    private void stopGps() {
        if (gps != null) getSystemService(LocationManager.class).removeUpdates(gps);
        gps = null;
    }

    /** Same record as Rayhunter's GPS file. */
    private void position(double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return; // fixed coordinates not filled in yet
        synchronized (HunterService.class) { lastLat = lat; lastLon = lon; }
        synchronized (recorder) {
            String name = recordingName();
            if (handle == 0 || name == null) return;
            try (FileOutputStream o = new FileOutputStream(Store.part(this, name, "-gps.ndjson"), true)) {
                long last;
                synchronized (HunterService.class) { last = lastMessageAt; }
                o.write((new JSONObject().put("latest_packet_timestamp", last == 0 ? JSONObject.NULL : last / 1000)
                        .put("system_time", System.currentTimeMillis() / 1000).put("lat", lat).put("lon", lon) + "\n").getBytes(StandardCharsets.UTF_8));
            } catch (IOException | JSONException e) { Journal.add(this, "GPS: " + e.getMessage()); }
        }
    }

    // ---- indicators

    private void set(Phase p, String text) {
        synchronized (HunterService.class) { phase = p; detail = text; }
        Journal.add(this, text);
        main.post(this::paint);
    }

    /** Refreshes the ongoing notification and the coloured line at the top of the screen. */
    private void paint() {
        if (!running) return;
        getSystemService(NotificationManager.class).notify(1, note());
        JSONObject cfg = Config.get(this);
        WindowManager wm = getSystemService(WindowManager.class);
        if (cfg.optInt("ui_level") != Config.UI_SUBTLE || !Settings.canDrawOverlays(this)) {
            if (line != null) { wm.removeViewImmediate(line); line = null; }
            return;
        }
        if (line == null) {
            line = new View(this);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1, Math.round(3 * getResources().getDisplayMetrics().density),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP;
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            wm.addView(line, p);
        }
        int color;
        synchronized (HunterService.class) {
            color = worst > 1 ? 0xffff4b3e : worst == 1 ? 0xffffc93c : phase != Phase.LISTENING || messages == 0 ? 0xffffffff
                    : cfg.optBoolean("colorblind_mode") ? 0xff4da3ff : 0xff3ddc97;
        }
        line.setBackgroundColor(color);
    }

    private Notification note() {
        String text;
        synchronized (HunterService.class) {
            text = phase == Phase.STARTING ? detail : messages == 0 ? "Esperando mensajes LTE"
                    : alerts.isEmpty() ? "Escuchando, sin alertas" : "Escuchando, alertas: " + alerts.size();
        }
        String ch = Config.get(this).optInt("ui_level") == Config.UI_INVISIBLE ? CH_QUIET : CH_STATE;
        return new Notification.Builder(this, ch).setSmallIcon(R.drawable.stat).setContentTitle("Rayhunter")
                .setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(this)).build();
    }

    private static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    static void raise(Context c, int id, String title, String text) {
        channels(c);
        c.getSystemService(NotificationManager.class).notify(id, new Notification.Builder(c, CH_ALERT)
                .setSmallIcon(R.drawable.stat).setColor(0xffff8a1f).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(c)).build());
    }
}
