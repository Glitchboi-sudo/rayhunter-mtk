// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.os.Build;
import android.telephony.CellIdentityLte;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellSignalStrengthLte;
import android.telephony.ServiceState;
import android.telephony.TelephonyManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/** Fills antenna JSON from Android Telephony (LilyGO CPSI/CEREG-like fields, no AT). */
final class CellEnrich {
    private static final int[][] BANDS = {
            {1, 0, 599, 2110, -190}, {2, 600, 1199, 1930, -80}, {3, 1200, 1949, 1805, -95}, {4, 1950, 2399, 2110, -400},
            {5, 2400, 2649, 869, -45}, {7, 2750, 3449, 2620, -120}, {8, 3450, 3799, 925, -45}, {12, 5010, 5179, 729, -30},
            {13, 5180, 5279, 746, 31}, {14, 5280, 5379, 758, 30}, {17, 5730, 5849, 734, -30}, {20, 6150, 6449, 791, 41},
            {25, 8040, 8689, 1930, -80}, {26, 8690, 9039, 859, -45}, {28, 9210, 9659, 758, -55}, {29, 9660, 9769, 717, Integer.MIN_VALUE},
            {30, 9770, 9869, 2350, -45}, {38, 37750, 38249, 2570, 0}, {39, 38250, 38649, 1880, 0}, {40, 38650, 39649, 2300, 0},
            {41, 39650, 41589, 2496, 0}, {42, 41590, 43589, 3400, 0}, {43, 43590, 45589, 3600, 0}, {48, 55240, 56739, 3550, 0},
            {66, 66436, 67335, 2110, -400}, {71, 68586, 68935, 617, 46},
    };

    private CellEnrich() { }

    static void merge(TelephonyManager tm, Map<String, JSONObject> cells, long now) throws JSONException {
        if (tm == null) return;
        List<CellInfo> scan = tm.getAllCellInfo();
        if (scan == null || scan.isEmpty()) return;
        String rat = ratLabel(tm.getDataNetworkType());
        ServiceState ss = tm.getServiceState();
        int regState = ceregLike(ss);
        for (CellInfo raw : scan) {
            if (!(raw instanceof CellInfoLte)) continue;
            CellInfoLte lte = (CellInfoLte) raw;
            CellIdentityLte id = lte.getCellIdentity();
            CellSignalStrengthLte sig = lte.getCellSignalStrength();
            int earfcn = id.getEarfcn();
            int pci = id.getPci();
            if (invalid(earfcn) || invalid(pci) || pci < 0 || pci > 503) continue;
            String key = earfcn + "/" + pci;
            JSONObject c = cells.get(key);
            boolean registered = lte.isRegistered();
            if (c == null) {
                if (!registered) continue;
                c = new JSONObject().put("earfcn", earfcn).put("pci", pci).put("first", now);
            }
            fillIdentity(c, id);
            fillSignal(c, sig);
            freqFromEarfcn(c, earfcn);
            c.put("cellType", registered ? "serving" : "neighbor");
            if (registered) {
                if (regState >= 0) c.put("regState", regState);
                if (!rat.isEmpty()) c.put("rat", rat);
            }
            cells.put(key, c.put("telephonyAt", now));
        }
    }

    private static void fillIdentity(JSONObject c, CellIdentityLte id) throws JSONException {
        if (Build.VERSION.SDK_INT >= 28) {
            String mcc = id.getMccString(), mnc = id.getMncString();
            if (mcc != null && !mcc.isEmpty()) c.put("mcc", mcc);
            if (mnc != null && !mnc.isEmpty()) c.put("mnc", mnc);
        } else {
            int mcc = id.getMcc(), mnc = id.getMnc();
            if (mcc > 0) c.put("mcc", String.format(java.util.Locale.ROOT, "%03d", mcc));
            if (mnc >= 0) c.put("mnc", String.format(java.util.Locale.ROOT, "%02d", mnc));
        }
        int tac = id.getTac();
        if (!invalid(tac)) c.put("tac", tac);
        int ci = id.getCi();
        if (ci > 0 && ci <= 0x0fffffffL) {
            c.put("cid", ci);
            c.put("enodeb", ci >>> 8);
            c.put("sector", ci & 0xff);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            int[] bands = id.getBands();
            if (bands != null && bands.length > 0 && bands[0] > 0) c.put("band", bands[0]);
        }
    }

    private static void fillSignal(JSONObject c, CellSignalStrengthLte sig) throws JSONException {
        if (sig == null) return;
        int rssi = sig.getRssi();
        if (!invalid(rssi)) c.put("rssi", rssi);
        int rsrp = sig.getRsrp();
        if (!invalid(rsrp)) c.put("rsrp", rsrp);
        int rsrq = sig.getRsrq();
        if (!invalid(rsrq)) c.put("rsrq", rsrq);
        int rssnr = sig.getRssnr();
        if (!invalid(rssnr)) c.put("sinr", rssnr);
    }

    private static void freqFromEarfcn(JSONObject c, int earfcn) throws JSONException {
        for (int[] b : BANDS) {
            if (earfcn < b[1] || earfcn > b[2]) continue;
            int band = b[0];
            if (!c.has("band")) c.put("band", band);
            float delta = (earfcn - b[1]) / 10f;
            c.put("dlMhz", Math.round(b[3] + delta));
            if (b[4] != Integer.MIN_VALUE) c.put("ulMhz", Math.round(b[3] + b[4] + delta));
            return;
        }
    }

    private static boolean invalid(int v) {
        return v == Integer.MAX_VALUE || v == 0;
    }

    /** CEREG-style 0..5 for the UI (best effort via {@link ServiceState}). */
    private static int ceregLike(ServiceState ss) {
        if (ss == null) return -1;
        int legacy = ss.getState();
        if (legacy == ServiceState.STATE_IN_SERVICE) return ss.getRoaming() ? 5 : 1;
        if (legacy == ServiceState.STATE_OUT_OF_SERVICE) return 0;
        if (legacy == ServiceState.STATE_EMERGENCY_ONLY) return 2;
        return 4;
    }

    private static String ratLabel(int type) {
        if (type == TelephonyManager.NETWORK_TYPE_LTE) return "LTE";
        if (type == 20) return "NR"; // TelephonyManager.NETWORK_TYPE_NR
        if (type == TelephonyManager.NETWORK_TYPE_GSM) return "GSM";
        if (type == TelephonyManager.NETWORK_TYPE_UMTS || type == TelephonyManager.NETWORK_TYPE_HSDPA
                || type == TelephonyManager.NETWORK_TYPE_HSUPA || type == TelephonyManager.NETWORK_TYPE_HSPA
                || type == TelephonyManager.NETWORK_TYPE_HSPAP) return "WCDMA";
        if (type == TelephonyManager.NETWORK_TYPE_EDGE || type == TelephonyManager.NETWORK_TYPE_GPRS) return "2G";
        return type == TelephonyManager.NETWORK_TYPE_UNKNOWN ? "" : "RAT" + type;
    }
}