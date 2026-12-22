// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.net.Credentials;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs as root through app_process. Subscribes to MediaTek's own md_monitor daemon and streams the
 * raw RRC/NAS messages to the app. It never writes to the modem firmware or to any partition.
 *
 * Frame: u32 length (of the rest), u8 kind, body. Big endian.
 * kind 1 (message): i64 epoch ms, u32 channel id, u32 trace id, i32 EARFCN, i32 PCI (-1 if unknown), payload.
 * kind 2 (status), kind 3 (ready), kind 4 (error): UTF-8 text.
 */
public final class RootBridge {
    static final String SOCKET = "mx.rayhunter.mtk.bridge";
    static final int MESSAGE = 1, STATUS = 2, READY = 3, ERROR = 4;

    private static final String CTRL = "/vendor/bin/md_monitor_ctrl";
    private static final String SERVICE = "vendor.mediatek.hardware.mdmonitor.IMDMonitorService";
    private static final String CALLBACK = "vendor.mediatek.hardware.mdmonitor.IMDMonitorClientCallback";
    private static final int TX_REGISTER_CALLBACK = 2, TX_MCP_RECEIVER = 1;
    private static final int MCP_MAGIC = 0xf4e8cdae, MCP_TRAP = 0xcaac, TRAP_OTA = 2;
    private static final int MESSAGE_MARKER = 0x8d9a9a8f;
    /** LTE RRC channels and LTE NAS, as numbered in the modem's layout file (#GLOBAL_ID). */
    private static final int[] CHANNELS = {700, 701, 702, 703, 704, 705, 706, 707, 800, 801};
    /** Any EM message works: the monitor channel has to be up before OTA can be requested. */
    private static final int PRIMER_EM = 16619;

    private final DataOutputStream out;
    private String session;
    private boolean opened;

    private RootBridge(OutputStream o) { out = new DataOutputStream(o); }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("stdout")) {
            RootBridge b = new RootBridge(System.out);
            Runtime.getRuntime().addShutdownHook(new Thread(b::stop));
            try { b.start(); Thread.sleep(Long.parseLong(args[1]) * 1000); }
            catch (Exception e) { b.send(ERROR, String.valueOf(e.getMessage())); }
            System.exit(0);
        }
        LocalServerSocket server = new LocalServerSocket(SOCKET); // fails if a bridge is already running
        monitorOff(); // a bridge killed mid-session cannot clean up after itself
        while (true) {
            try (LocalSocket client = server.accept()) {
                Credentials c = client.getPeerCredentials();
                // Only our own app may read radio messages. Looked up each time: a reinstall changes it.
                if (c.getUid() != android.system.Os.stat("/data/data/mx.rayhunter.mtk").st_uid) continue;
                serve(client);
            } catch (IOException | android.system.ErrnoException e) {
                System.err.println("client: " + e);
            }
        }
    }

    private static void serve(LocalSocket client) throws IOException {
        RootBridge b = new RootBridge(client.getOutputStream());
        try {
            b.start();
            InputStream in = client.getInputStream();
            while (in.read() != -1) { } // the app closes the socket to stop
        } catch (Exception e) {
            b.send(ERROR, String.valueOf(e.getMessage()));
        } finally {
            b.stop();
        }
    }

    private void start() throws Exception {
        if (!new File(CTRL).exists()) throw new IOException("Este teléfono no tiene md_monitor de MediaTek");
        opened = true;
        send(STATUS, "Arrancando el monitor del módem");
        if (!"running".equals(run("getprop", "init.svc.md_monitor").trim())) {
            run("setprop", "ctl.start", "md_monitor");
        }
        IBinder service = null;
        for (int i = 0; i < 40 && service == null; i++) {
            Thread.sleep(150);
            service = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("checkService", String.class).invoke(null, SERVICE + "/default");
        }
        if (service == null) throw new IOException("md_monitor no respondió");
        service.linkToDeath(() -> send(ERROR, "md_monitor se detuvo"), 0);

        Matcher m = Pattern.compile("(\\d{6,})\\s*$").matcher(run(CTRL, "--create-session", "level=2").trim());
        if (!m.find()) throw new IOException("No se pudo crear la sesión");
        session = m.group(1);

        String receiver = "rayhunter";
        register(service, session + receiver);
        ctrl("--set-trap-receiver", "servername=" + receiver);
        ctrl("--subscribe-trap", "type=EM", "msgId=" + PRIMER_EM);
        send(STATUS, "Abriendo el canal del módem (unos 10 s)");
        ctrl("--enable-trap");
        Thread.sleep(4500);
        int ok = 0;
        for (int ch : CHANNELS) if (ctrl("--subscribe-trap", "type=OTA", "msgId=" + ch) == 0) ok++;
        if (ok == 0) throw new IOException("El módem rechazó la suscripción a mensajes de radio");
        send(READY, "Escuchando " + ok + " canales");
    }

    private synchronized void stop() {
        if (session != null) {
            try { ctrl("--disable-trap"); run(CTRL, "--close-session", "sessionId=" + session); }
            catch (Exception ignored) { }
            session = null;
        }
        if (!opened) return;
        opened = false;
        monitorOff();
    }

    /** The monitor is off by default; only the vendor's persistent switch means someone else wants it on. */
    private static void monitorOff() {
        try {
            String keep = run("getprop", "persist.vendor.mdmmonitor").trim();
            if (keep.isEmpty() || keep.equals("0")) run("setprop", "ctl.stop", "md_monitor");
        } catch (Exception ignored) { }
    }

    private void register(IBinder service, String name) throws Exception {
        Binder cb = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                    throws android.os.RemoteException {
                if (code == TX_MCP_RECEIVER) {
                    data.enforceInterface(CALLBACK);
                    byte[] mcp = data.createByteArray();
                    try { onMcp(mcp); } catch (RuntimeException e) { System.err.println("mcp: " + e); }
                    reply.writeNoException();
                    reply.writeInt(1);
                    return true;
                }
                if (code == 0xffffff) { reply.writeNoException(); reply.writeInt(1); return true; }
                return super.onTransact(code, data, reply, flags);
            }
        };
        cb.attachInterface(null, CALLBACK);
        java.lang.reflect.Method vintf = Binder.class.getDeclaredMethod("markVintfStability");
        vintf.setAccessible(true);
        vintf.invoke(cb);
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE);
            data.writeString(name);
            data.writeStrongBinder(cb);
            service.transact(TX_REGISTER_CALLBACK, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
    }

    private void onMcp(byte[] mcp) {
        if (mcp == null) return;
        if (System.getenv("RH_DEBUG") != null) {
            StringBuilder s = new StringBuilder("MCP ");
            for (byte x : mcp) s.append(String.format("%02x", x));
            System.err.println(s);
        }
        ByteBuffer b = ByteBuffer.wrap(mcp).order(ByteOrder.LITTLE_ENDIAN);
        while (b.remaining() >= 10) {
            if (b.getInt(b.position()) != MCP_MAGIC) { b.get(); continue; }
            b.getInt();
            int type = b.getShort() & 0xffff, len = b.getInt();
            if (len < 0 || len > b.remaining()) return;
            int end = b.position() + len;
            while (type == MCP_TRAP && end - b.position() >= 5) {
                int kind = b.get(), tlv = b.getInt();
                if (tlv < 0 || tlv > end - b.position()) break;
                byte[] body = new byte[tlv];
                b.get(body);
                if (kind == TRAP_OTA) onOta(body);
            }
            b.position(end);
        }
    }

    /**
     * Layout: u32 trace id, u16, u16, parameters, marker, u16 version, u16 channel id, u16, u16 length,
     * message. RRC traces carry EARFCN (u32) and PCI (u16) as their first two parameters.
     */
    private void onOta(byte[] t) {
        ByteBuffer b = ByteBuffer.wrap(t).order(ByteOrder.LITTLE_ENDIAN);
        int at = 8;
        while (at + 12 <= t.length && b.getInt(at) != MESSAGE_MARKER) at++;
        if (at + 12 > t.length) return;
        int channel = b.getShort(at + 6) & 0xffff, len = b.getShort(at + 10) & 0xffff, body = at + 12;
        if (len > t.length - body) return;
        int trace = b.getInt(0);
        boolean cell = at >= 14 && channel >= 700 && channel < 800;
        ByteBuffer o = ByteBuffer.allocate(24 + len);
        o.putLong(System.currentTimeMillis()).putInt(channel).putInt(trace);
        o.putInt(cell ? b.getInt(8) : -1).putInt(cell ? b.getShort(12) & 0xffff : -1);
        o.put(t, body, len);
        send(MESSAGE, o.array());
    }

    private int ctrl(String action, String... args) throws Exception {
        String[] c = new String[args.length + 4];
        c[0] = CTRL; c[1] = action; c[2] = "doerId=" + session; c[3] = "sessionId=" + session;
        System.arraycopy(args, 0, c, 4, args.length);
        Matcher m = Pattern.compile("resp = \\[(\\d+)\\]").matcher(run(c));
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).directory(new File("/data/local/tmp")).start();
        p.getOutputStream().close();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = p.getInputStream().read(buf)) > 0; ) o.write(buf, 0, n);
        if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly();
        return o.toString("UTF-8");
    }

    private void send(int kind, String s) { send(kind, s.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }

    private void send(int kind, byte[] body) {
        synchronized (out) {
            try { out.writeInt(body.length + 1); out.writeByte(kind); out.write(body); out.flush(); }
            catch (IOException ignored) { }
        }
    }
}
