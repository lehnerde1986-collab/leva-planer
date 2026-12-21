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
            if (w > 0 && h > 60) want = (w - 12.0) / (h - 52.0);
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
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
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
        if (ACT_TICK.equals(a)) prefs(c).edit().clear().apply();
        if (ACT_TICK.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a) || Intent.ACTION_BOOT_COMPLETED.equals(a)) refreshAll(c);
    }

    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, PlanWidget.class));
        for (int id : ids) draw(c, m, id);
        if (ids.length > 0) scheduleMidnight(c);
    }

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
        v.setTextViewText(R.id.plan_date, label(off));
        v.setViewVisibility(R.id.plan_prev, off > 0 ? View.VISIBLE : View.INVISIBLE);
        v.setViewVisibility(R.id.plan_next, off < MAX_OFF && hasDay(c, day(off + 1)) ? View.VISIBLE : View.INVISIBLE);
        v.setOnClickPendingIntent(R.id.plan_prev, nav(c, ACT_PREV, id, 1000 + id * 2));
        v.setOnClickPendingIntent(R.id.plan_next, nav(c, ACT_NEXT, id, 1001 + id * 2));
        v.setViewVisibility(R.id.plan_today, off > 0 ? View.VISIBLE : View.GONE);
        v.setOnClickPendingIntent(R.id.plan_today, nav(c, ACT_TODAY, id, 50000 + id));
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_VIEW);
        open.putExtra("view", "belegung");
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.plan_img, pi);
        v.setOnClickPendingIntent(R.id.plan_date, pi);
        m.updateAppWidget(id, v);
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
