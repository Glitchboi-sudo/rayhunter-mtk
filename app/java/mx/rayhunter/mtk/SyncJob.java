// SPDX-License-Identifier: GPL-3.0-only
package mx.rayhunter.mtk;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

/** Periodic WebDAV uploads (job 1) and release checks (job 2). Android's shortest period is 15 minutes. */
public final class SyncJob extends JobService {
    private static final long MIN = 15 * 60_000, UPDATE_EVERY = 6 * 3600_000;

    static void schedule(Context c) {
        JSONObject cfg = Config.get(c), w = cfg.optJSONObject("webdav");
        plan(c, 1, !w.optString("url").isEmpty(), Math.max(MIN, w.optLong("poll_interval_secs") * 1000));
        plan(c, 2, cfg.optBoolean("auto_check_updates"), UPDATE_EVERY);
    }

    private static void plan(Context c, int id, boolean on, long period) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        JobInfo old = js.getPendingJob(id);
        if (!on) { js.cancel(id); return; }
        if (old != null && old.getIntervalMillis() == period) return;
        js.schedule(new JobInfo.Builder(id, new ComponentName(c, SyncJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(period).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try {
                if (p.getJobId() == 1) Net.upload(this, false);
                else {
                    String before = getSharedPreferences("update", 0).getString("told", "");
                    JSONObject u = Net.checkUpdate(this);
                    if (u.getBoolean("newer") && !before.equals(u.getString("latest"))) {
                        getSharedPreferences("update", 0).edit().putString("told", u.getString("latest")).apply();
                        String text = "Rayhunter " + u.getString("latest") + " está disponible; esta app usa " + u.getString("current") + ".";
                        if (Config.notifies(Config.get(this), "Update")) HunterService.raise(this, 5, "Nueva versión de Rayhunter", text);
                        Net.ntfy(this, "Update", text);
                    }
                }
            } catch (IOException | JSONException e) {
                Journal.add(this, (p.getJobId() == 1 ? "WebDAV" : "Actualizaciones") + ": " + e.getMessage());
            }
            jobFinished(p, false);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return false; }
}
