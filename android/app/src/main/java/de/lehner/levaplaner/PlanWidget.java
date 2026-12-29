package de.lehner.levaplaner;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.RemoteViews;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class PlanWidget extends AppWidgetProvider {
    static final String ACT_TICK = "de.lehner.levaplaner.PLAN_TICK";
    static final String ACT_PREV = "de.lehner.levaplaner.PLAN_PREV";
    static final String ACT_NEXT = "de.lehner.levaplaner.PLAN_NEXT";
    static final String ACT_TODAY = "de.lehner.levaplaner.PLAN_TODAY";
    static final String ACT_DAY = "de.lehner.levaplaner.PLAN_DAY";
    static final int[] TABS = {R.id.plan_t0, R.id.plan_t1, R.id.plan_t2, R.id.plan_t3, R.id.plan_t4, R.id.plan_t5, R.id.plan_t6};
    static final int MAX_OFF = 6;
    static final double[] RATIOS = {0.8, 1.0, 1.15, 1.3, 1.45, 1.6, 1.8, 2.0, 2.3};

    static String today() { return day(0); }

    static String day(int off) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, off);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(c.getTime());
    }

    static String label(int off) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, off);
        String d = new SimpleDateFormat("EE dd.MM.", Locale.GERMANY).format(c.getTime()).replace(".,", "");
        String w = off == 0 ? "Heute, " : off == 1 ? "Morgen, " : "";
        return "Münsingen · " + w + d;
    }

    static File planFile(Context c, String day) { return new File(c.getFilesDir(), "plan-" + day + ".png"); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("planwidget", Context.MODE_PRIVATE); }

    static File pickFile(Context c, AppWidgetManager m, int id, String day) {
        double want = 1.34;
        try {
            android.os.Bundle o = m.getAppWidgetOptions(id);
            boolean land = c.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            int w = land ? o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
            int h = land ? o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
            if (w > 0 && h > 60) want = (w - 20.0) / (h - 64.0);
        } catch (Throwable ignored) {}
        int best = -1; double bd = 1e9;
        for (int j = 0; j < RATIOS.length; j++) {
            File f = new File(c.getFilesDir(), "plan-" + day + "-r" + j + ".png");
            if (!f.exists()) continue;
            double d = Math.abs(Math.log(RATIOS[j] / want));
            if (d < bd) { bd = d; best = j; }
        }
        if (best >= 0) return new File(c.getFilesDir(), "plan-" + day + "-r" + best + ".png");
        return planFile(c, day);
    }

    static boolean hasDay(Context c, String day) {
        return planFile(c, day).exists() || new File(c.getFilesDir(), "plan-" + day + "-r1.png").exists();
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, android.os.Bundle o) {
        draw(c, m, id);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
        scheduleMidnight(c);
        WgSync.plan(c);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
        if (ACT_DAY.equals(a)) {
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            int off = Math.max(0, Math.min(MAX_OFF, i.getIntExtra("off", 0)));
            if (id < 0) return;
            prefs(c).edit().putInt("off_" + id, off).apply();
            draw(c, AppWidgetManager.getInstance(c), id);
            return;
        }
        if (ACT_PREV.equals(a) || ACT_NEXT.equals(a) || ACT_TODAY.equals(a)) {
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            if (id < 0) return;
            SharedPreferences p = prefs(c);
            int off = ACT_TODAY.equals(a) ? 0 : p.getInt("off_" + id, 0) + (ACT_NEXT.equals(a) ? 1 : -1);
            if (off < 0) off = 0;
            if (off > MAX_OFF) off = MAX_OFF;
            p.edit().putInt("off_" + id, off).apply();
            draw(c, AppWidgetManager.getInstance(c), id);
            return;
        }
        if (WgSync.ACT_SYNC.equals(a)) { WgSync.tick(c); return; }
        if (ACT_TICK.equals(a)) prefs(c).edit().clear().apply();
        if (ACT_TICK.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a) || Intent.ACTION_BOOT_COMPLETED.equals(a)) refreshAll(c);
    }

    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, PlanWidget.class));
        for (int id : ids) draw(c, m, id);
        if (ids.length > 0) { scheduleMidnight(c); WgSync.plan(c); }
    }

    /** Reiter Mo–So: vergangene Tage dieser Woche zeigen schon den Tag der nächsten Woche (heller). */
    static void tabs(Context c, RemoteViews v, int id, int sel) {
        Calendar now = Calendar.getInstance();
        int dow = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Mo=0 … So=6
        String[] wd = {"Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"};
        for (int k = 0; k < 7; k++) {
            int off = (k - dow + 7) % 7;
            Calendar d = Calendar.getInstance();
            d.add(Calendar.DAY_OF_YEAR, off);
            boolean next = k < dow, isSel = off == sel, isToday = off == 0;
            String num = String.valueOf(d.get(Calendar.DAY_OF_MONTH));
            android.text.SpannableString t = new android.text.SpannableString(wd[k] + " " + num);
            t.setSpan(new android.text.style.RelativeSizeSpan(0.72f), 0, 2, 0);
            t.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 3, t.length(), 0);
            v.setTextViewText(TABS[k], t);
            v.setInt(TABS[k], "setBackgroundResource", isSel ? (isToday ? R.drawable.wg_tab_selt : R.drawable.wg_tab_sel) : isToday ? R.drawable.wg_tab_t : next ? R.drawable.wg_tab_nx : R.drawable.wg_tab);
            v.setTextColor(TABS[k], isSel ? Color.WHITE : Color.parseColor("#173d12"));
            v.setViewPadding(TABS[k], dp(c, 2), 0, dp(c, 2), 0);
            v.setContentDescription(TABS[k], wd[k] + " " + new SimpleDateFormat("d. MMMM", Locale.GERMANY).format(d.getTime()) + (isToday ? ", heute" : ""));
            Intent t2 = new Intent(c, PlanWidget.class).setAction(ACT_DAY).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra("off", off);
            v.setOnClickPendingIntent(TABS[k], PendingIntent.getBroadcast(c, 60000 + id * 10 + k, t2, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
    }

    static int dp(Context c, int x) { return Math.round(x * c.getResources().getDisplayMetrics().density); }

    static PendingIntent nav(Context c, String act, int id, int code) {
        Intent t = new Intent(c, PlanWidget.class);
        t.setAction(act);
        t.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(c, code, t, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void draw(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.plan_widget);
        int off = prefs(c).getInt("off_" + id, 0);
        File f = pickFile(c, m, id, day(off));
        Bitmap bm = null;
        if (f.exists()) {
            try { bm = BitmapFactory.decodeFile(f.getAbsolutePath()); } catch (Throwable ignored) { bm = null; }
        }
        if (bm != null) {
            v.setImageViewBitmap(R.id.plan_img, bm);
            v.setViewVisibility(R.id.plan_img, View.VISIBLE);
            v.setViewVisibility(R.id.plan_empty, View.GONE);
        } else {
            v.setViewVisibility(R.id.plan_img, View.GONE);
            v.setViewVisibility(R.id.plan_empty, View.VISIBLE);
        }
        grid(c, v, id, f, bm != null);
        tabs(c, v, id, off);
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_VIEW);
        open.putExtra("view", "belegung");
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.plan_open, pi);
        m.updateAppWidget(id, v);
    }

    static final int GR = 12, GC = 16;

    /** Unsichtbares Tipp-Raster über dem Plan: nur Felder auf einem an/ab-Namen öffnen dessen Infos. */
    static void grid(Context c, RemoteViews v, int id, File f, boolean show) {
        v.removeAllViews(R.id.plan_grid);
        if (!show) return;
        org.json.JSONArray H = null;
        try {
            File hf = new File(f.getParentFile(), f.getName().replace("plan-", "hits-").replace(".png", ".json"));
            if (hf.exists()) {
                byte[] b = new byte[(int) hf.length()];
                try (java.io.FileInputStream in = new java.io.FileInputStream(hf)) { int n = 0; while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; } }
                H = new org.json.JSONArray(new String(b, "UTF-8"));
            }
        } catch (Throwable ignored) { H = null; }
        if (H == null || H.length() == 0) return;
        for (int r = 0; r < GR; r++) {
            RemoteViews row = new RemoteViews(c.getPackageName(), R.layout.wg_row);
            double ry0 = (double) r / GR, ry1 = (double) (r + 1) / GR;
            boolean any = false;
            for (int q = 0; q < H.length() && !any; q++) { org.json.JSONObject h = H.optJSONObject(q); if (h != null && h.optDouble("y1") > ry0 && h.optDouble("y0") < ry1) any = true; }
            if (!any) { v.addView(R.id.plan_grid, row); continue; }
            for (int k = 0; k < GC; k++) {
                RemoteViews cell = new RemoteViews(c.getPackageName(), R.layout.wg_cell);
                double x0 = (double) k / GC, x1 = (double) (k + 1) / GC, y0 = (double) r / GR, y1 = (double) (r + 1) / GR;
                org.json.JSONObject best = null; double ba = 0;
                for (int q = 0; q < H.length(); q++) {
                    org.json.JSONObject h = H.optJSONObject(q);
                    if (h == null) continue;
                    double ox = Math.min(x1, h.optDouble("x1")) - Math.max(x0, h.optDouble("x0"));
                    double oy = Math.min(y1, h.optDouble("y1")) - Math.max(y0, h.optDouble("y0"));
                    if (ox <= 0 || oy <= 0) continue;
                    double a = ox * oy;
                    if (a > ba) { ba = a; best = h; }
                }
                if (best != null && ba > 0.18 * (x1 - x0) * (y1 - y0)) {
                    Intent o = new Intent(c, WgPopActivity.class);
                    o.setAction(Intent.ACTION_VIEW);
                    o.putExtra("bid", best.optString("id"));
                    o.putExtra("bk", best.optString("k"));
                    o.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    cell.setOnClickPendingIntent(R.id.wg_cell, PendingIntent.getActivity(c, 200000 + id * 400 + r * GC + k, o, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                }
                row.addView(R.id.wg_row, cell);
            }
            v.addView(R.id.plan_grid, row);
        }
    }

    static void scheduleMidnight(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            Intent t = new Intent(c, PlanWidget.class);
            t.setAction(ACT_TICK);
            PendingIntent pi = PendingIntent.getBroadcast(c, 8, t, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 30);
            cal.set(Calendar.MILLISECOND, 0);
            am.setAndAllowWhileIdle(AlarmManager.RTC, cal.getTimeInMillis(), pi);
        } catch (Throwable ignored) {}
    }
}
