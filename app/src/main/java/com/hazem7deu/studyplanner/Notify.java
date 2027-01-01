package com.hazem7deu.studyplanner;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * The morning plan notification.
 *
 * One local alarm a day, built from the plan already stored on the device. No server, no push,
 * no network: the alarm fires, reads planner.json, and posts the day's plan as the notification
 * text so the whole plan is readable without opening the app. The alarm is re-armed each time it
 * fires and again after a reboot or an app update.
 */
final class Notify {

    static final String PREFS = "notify";
    static final String K_ENABLED = "enabled";
    static final String K_HOUR = "hour";
    static final String K_MIN = "min";
    static final String CHANNEL = "plan";
    static final int ALARM_REQ = 1001;
    static final int NOTE_ID = 2001;

    private Notify() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean(K_ENABLED, false); }
    static int hour(Context c) { return prefs(c).getInt(K_HOUR, 7); }
    static int minute(Context c) { return prefs(c).getInt(K_MIN, 0); }

    static void configure(Context c, boolean on, int h, int m) {
        if (h < 0 || h > 23) h = 7;
        if (m < 0 || m > 59) m = 0;
        prefs(c).edit().putBoolean(K_ENABLED, on).putInt(K_HOUR, h).putInt(K_MIN, m).apply();
        if (on) schedule(c); else cancel(c);
    }

    static PendingIntent pending(Context c) {
        Intent i = new Intent(c, AlarmReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, ALARM_REQ, i, flags);
    }

    static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(c));
    }

    static long nextTrigger(int h, int m) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, h);
        t.set(Calendar.MINUTE, m);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (!t.after(Calendar.getInstance())) t.add(Calendar.DAY_OF_YEAR, 1);
        return t.getTimeInMillis();
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = nextTrigger(hour(c), minute(c));
        if (Build.VERSION.SDK_INT >= 23) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(c));
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pending(c));
        }
    }

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "خطة اليوم", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("تنبيه الصبح بخطة اليوم");
        nm.createNotificationChannel(ch);
    }

    static String read(File f) {
        if (!f.exists()) return "";
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        } finally {
            if (in != null) { try { in.close(); } catch (Exception ignored) {} }
        }
    }

    /** The day's plan, one block per subject, one line per task, straight from the stored state. */
    static String planText(Context c) {
        return planText(StoreFile.read(c, "planner.json"), today());
    }

    /** Today as the stored state writes it: yyyy-MM-dd. */
    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /**
     * The plan for one day. A task belongs to every day inside its span (from..to), so a task
     * running all week is still in Thursday's text. Lines come out in real time order.
     */
    static String planText(String raw, String today) {
        if (raw == null || raw.length() == 0) return "لسه مفيش خطة محفوظة. افتح التطبيق وسجّل مهامك.";
        try {
            JSONObject root = new JSONObject(raw);
            JSONArray subs = root.optJSONArray("subjects");
            if (subs == null) return "لسه مفيش خطة محفوظة. افتح التطبيق وسجّل مهامك.";
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (int i = 0; i < subs.length(); i++) {
                JSONObject s = subs.getJSONObject(i);
                JSONArray tasks = s.optJSONArray("tasks");
                if (tasks == null) continue;
                ArrayList<String> lines = new ArrayList<>();
                ArrayList<Integer> at = new ArrayList<>();
                for (int j = 0; j < tasks.length(); j++) {
                    JSONObject t = tasks.getJSONObject(j);
                    if (!spans(t, today)) continue;
                    String time = twelveHour(t.optString("time", ""));
                    String title = t.optString("title", "");
                    String line = (time.length() > 0 ? time + "  " : "") + title + (doneOn(t, today) ? "  ✓" : "");
                    int minute = minutes(t.optString("time", ""));
                    int k = lines.size();
                    lines.add(line);
                    at.add(minute);
                    // real time order: an untimed task first, then 7:00 before 10:00
                    while (k > 0 && at.get(k - 1) > minute) {
                        lines.set(k, lines.get(k - 1));
                        at.set(k, at.get(k - 1));
                        k--;
                    }
                    lines.set(k, line);
                    at.set(k, minute);
                }
                if (lines.isEmpty()) continue;
                sb.append(s.optString("name", "")).append("\n");
                for (int k = 0; k < lines.size(); k++) sb.append("• ").append(lines.get(k)).append("\n");
                count += lines.size();
            }
            if (count == 0) return "مفيش مهام متخططة النهاردة. افتح التطبيق وحدد مهامك.";
            return sb.toString().trim();
        } catch (Exception e) {
            return "خطة النهاردة جاهزة في التطبيق.";
        }
    }

    /** True when the day is one of the task's own days, or inside an older span (from..to). */
    static boolean spans(JSONObject t, String day) {
        JSONArray days = t.optJSONArray("days");
        if (days != null && days.length() > 0) {
            for (int i = 0; i < days.length(); i++) {
                if (day != null && day.equals(days.optString(i, ""))) return true;
            }
            return false;
        }
        String a = t.optString("from", "");
        String b = t.optString("to", "");
        if (a.length() == 0) a = t.optString("date", "");
        if (b.length() == 0) b = t.optString("date", "");
        if (a.length() == 0) a = b;
        if (b.length() == 0) b = a;
        if (a.length() == 0 || b.length() == 0) return false;
        if (a.compareTo(b) > 0) { String x = a; a = b; b = x; }
        return day.compareTo(a) >= 0 && day.compareTo(b) <= 0;
    }

    /** Whether the app shows the task ticked on that day: a weekly task keeps one tick per day. */
    static boolean doneOn(JSONObject t, String day) {
        JSONObject dd = t.optJSONObject("doneDays");
        if ("week".equals(t.optString("repeat", ""))) {
            if (dd == null || !dd.has(day)) return false;
            Object v = dd.opt(day);
            if (v instanceof Boolean) return ((Boolean) v).booleanValue();
            if (v instanceof Number) return ((Number) v).doubleValue() != 0;
            String str = String.valueOf(v);
            return v != null && str.length() > 0 && !"0".equals(str) && !"false".equals(str);
        }
        return t.optBoolean("done", false);
    }

    /** 24-hour "7:05" as minutes past midnight, or -1 when the task has no time. */
    static int minutes(String hhmm) {
        if (hhmm == null || hhmm.length() == 0) return -1;
        String[] p = hhmm.split(":");
        try {
            int h = Integer.parseInt(p[0].trim());
            int m = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (Exception e) {
            return -1;
        }
    }

    /** 24-hour "14:30" as the app shows it: 12-hour with Arabic ص/م and Latin digits. */
    static String twelveHour(String hhmm) {
        if (hhmm == null || hhmm.length() == 0) return "";
        String[] p = hhmm.split(":");
        try {
            int h = Integer.parseInt(p[0].trim());
            int m = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            String ap = h < 12 ? "ص" : "م";
            int h12 = h % 12;
            if (h12 == 0) h12 = 12;
            return h12 + ":" + (m < 10 ? "0" + m : "" + m) + " " + ap;
        } catch (Exception e) {
            return hhmm;
        }
    }

    static void show(Context c) {
        ensureChannel(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String text = planText(c);

        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int pf = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) pf |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(c, 1002, open, pf);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c);
        String first = text.split("\n")[0];
        b.setContentTitle("خطة النهاردة")
                .setContentText(first)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 21) b.setColor(0xFF6C4CF1);
        try {
            nm.notify(NOTE_ID, b.build());
        } catch (Exception ignored) {
            // permission revoked or notifications blocked: nothing to do
        }
    }
}
