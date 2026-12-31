package de.lehner.levaplaner;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Hält das Belegungs-Widget aktuell, auch wenn die App zu ist:
 * etwa jede Minute (nur bei eingeschaltetem Bildschirm) lädt ein unsichtbares Fenster die
 * neuesten Daten, zeichnet den Plan neu und schließt sich wieder.
 */
public class WgSync extends JobService {
    static final String ACT_SYNC = "de.lehner.levaplaner.PLAN_SYNC";
    static final int JOB_ID = 4711;
    static final long EVERY = 60_000L;
    static volatile boolean appVisible = false;
    static volatile long lastRun = 0;

    WebView web;
    JobParameters job;
    final Handler h = new Handler(Looper.getMainLooper());

    static boolean hasWidget(Context c) {
        try { return MainActivity.AppWidgetManagerHolder.count(c) > 0; } catch (Throwable e) { return false; }
    }

    /** nächsten Abgleich in etwa einer Minute planen */
    static void plan(Context c) {
        try {
            periodic(c);
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            Intent t = new Intent(c, PlanWidget.class).setAction(ACT_SYNC);
            PendingIntent pi = PendingIntent.getBroadcast(c, 9, t, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            long at = System.currentTimeMillis() + EVERY;
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Throwable ignored) {}
    }

    /** zusätzlich etwa alle 15 Minuten bei Internet – auch bei ausgeschaltetem Bildschirm (Bilder fürs Verschicken vorladen) */
    static void periodic(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js.getPendingJob(JOB_ID + 1) != null) return;
            js.schedule(new JobInfo.Builder(JOB_ID + 1, new ComponentName(c, WgSync.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(15 * 60_000L)
                    .setPersisted(true)
                    .build());
        } catch (Throwable ignored) {}
    }

    /** vom Wecker aufgerufen: Abgleich starten (wenn sinnvoll) und den nächsten planen */
    static void tick(Context c) {
        plan(c);
        try {
            if (appVisible) return;
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;
            if (System.currentTimeMillis() - lastRun < 40_000L) return;
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, WgSync.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setOverrideDeadline(5_000L)
                    .build();
            js.schedule(ji);
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        if (appVisible || web != null || System.currentTimeMillis() - lastRun < 40_000L) return false;
        job = p;
        lastRun = System.currentTimeMillis();
        try {
            web = new WebView(this);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setAllowFileAccess(false);
            s.setUserAgentString(s.getUserAgentString() + " LeVaPlanerApp/sync");
            web.addJavascriptInterface(new Object() {
                @JavascriptInterface public boolean setPlan(String day, String b64) { return save("plan-" + day + ".png", day, b64, true); }
                @JavascriptInterface public boolean setPlanR(String day, int j, String b64) { return j >= 0 && j <= 20 && save("plan-" + day + "-r" + j + ".png", day, b64, true); }
                @JavascriptInterface public boolean setHits(String day, int j, String json) { return j >= 0 && j <= 20 && save("hits-" + day + "-r" + j + ".json", day, json, false); }
                @JavascriptInterface public void planDone() { try { PlanWidget.refreshAll(WgSync.this); } catch (Exception ignored) {} }
                @JavascriptInterface public void syncDone() { h.post(() -> finish(false)); }
                @JavascriptInterface public void close() {}
                @JavascriptInterface public void openApp() {}
                @JavascriptInterface public boolean mediaHas(String file) { try { return file != null && !file.contains("/") && new java.io.File(MediaHub.dir(WgSync.this), file).exists(); } catch (Exception e) { return false; } }
                @JavascriptInterface public boolean mediaFetch(String file, String url) {
                    new Thread(() -> {
                        String err = MediaHub.fetchFile(WgSync.this, file, url);
                        h.post(() -> { try { if (web != null) web.evaluateJavascript("window.lvMediaGot&&lvMediaGot(" + org.json.JSONObject.quote(file == null ? "" : file) + "," + (err == null) + "," + org.json.JSONObject.quote(err == null ? "" : err) + ")", null); } catch (Throwable ignored) {} });
                    }).start();
                    return true;
                }
            }, "LVPop");
            web.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            });
            boolean full = (System.currentTimeMillis() / EVERY) % 15 == 0;
            web.loadUrl(MainActivity.HOME + (full ? "#wgsync=7" : "#wgsync=2"));
            h.postDelayed(() -> finish(false), 150_000L);
            return true;
        } catch (Throwable e) {
            finish(false);
            return false;
        }
    }

    void finish(boolean again) {
        h.removeCallbacksAndMessages(null);
        if (web != null) { try { web.stopLoading(); web.destroy(); } catch (Throwable ignored) {} web = null; }
        if (job != null) { JobParameters p = job; job = null; try { jobFinished(p, again); } catch (Throwable ignored) {} }
    }

    @Override
    public boolean onStopJob(JobParameters p) { job = null; finish(false); return false; }

    boolean save(String name, String day, String data, boolean b64) {
        try {
            if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}") || data == null) return false;
            byte[] out;
            if (b64) { int k = data.indexOf(','); out = android.util.Base64.decode(k >= 0 ? data.substring(k + 1) : data, android.util.Base64.DEFAULT); }
            else out = data.getBytes("UTF-8");
            java.io.File f = new java.io.File(getFilesDir(), name + ".tmp");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(out); }
            return f.renameTo(new java.io.File(getFilesDir(), name));
        } catch (Exception e) { return false; }
    }
}
