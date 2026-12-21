package de.lehner.levaplaner;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(new Date()); }

    static File planFile(Context c, String day) { return new File(c.getFilesDir(), "plan-" + day + ".png"); }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
        scheduleMidnight(c);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
        if (ACT_TICK.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a) || Intent.ACTION_BOOT_COMPLETED.equals(a)) refreshAll(c);
    }

    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, PlanWidget.class));
        for (int id : ids) draw(c, m, id);
        if (ids.length > 0) scheduleMidnight(c);
    }

    static void draw(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.plan_widget);
        File f = planFile(c, today());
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
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_VIEW);
        open.putExtra("view", "belegung");
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.plan_root, pi);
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
