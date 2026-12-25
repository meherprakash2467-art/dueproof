package com.prakash.duevault;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class Reminders extends BroadcastReceiver {

    private static final String ALARM = "com.prakash.duevault.REMIND";
    private static final String TEST = "com.prakash.duevault.TEST";
    private static final String CHANNEL = "DUEPROOF_REMINDERS";

    // Aage wale reminders ke alarm lagata hai, chhoot gaye reminders turant dikhata hai
    static void sync(Context context) {
        try (DueDb db = new DueDb(context)) {
            for (DueDb.Due d : db.all()) {
                if (d.paid || !d.reminder || d.dueMs == 0) {
                    cancel(context, d.id);
                    continue;
                }
                long at = timeFor(context, d.dueMs);
                if (at > System.currentTimeMillis()) {
                    schedule(context, at, alarmIntent(context, d.id));
                } else {
                    notifyDue(context, d);
                }
            }
        }
    }

    static void cancel(Context context, long id) {
        context.getSystemService(AlarmManager.class).cancel(alarmIntent(context, id));
        context.getSystemService(NotificationManager.class).cancel((int) id);
    }

    // Ek abhi, ek 10 second baad alarm se, aur phone ki settings ka haal
    static void test(Context context) {
        show(context, -1, "Test 1: instant", "Notifications are working");
        PendingIntent intent = PendingIntent.getBroadcast(context, 0,
                new Intent(context, Reminders.class).setAction(TEST),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        schedule(context, System.currentTimeMillis() + 10_000, intent);
        new android.app.AlertDialog.Builder(context)
                .setTitle("Reminder check")
                .setMessage(status(context))
                .setPositiveButton("OK", null)
                .show();
    }

    private static String status(Context context) {
        NotificationChannel channel = context.getSystemService(NotificationManager.class)
                .getNotificationChannel(CHANNEL);
        boolean channelOn = channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
        boolean exact = android.os.Build.VERSION.SDK_INT < 31
                || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
        boolean free = context.getSystemService(android.os.PowerManager.class)
                .isIgnoringBatteryOptimizations(context.getPackageName());
        boolean receiver = true;
        try {
            context.getPackageManager().getReceiverInfo(
                    new android.content.ComponentName(context, Reminders.class), 0);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            receiver = false;
        }
        return "Reminder channel: " + (channelOn ? "OK" : "OFF")
                + "\nExact alarm: " + (exact ? "OK" : "OFF")
                + "\nBattery: " + (free ? "OK" : "Restricted")
                + "\nManifest receiver: " + (receiver ? "OK" : "MISSING");
    }

    // setAlarmClock ko Android sabse zyada priority deta hai
    private static void schedule(Context context, long at, PendingIntent intent) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (android.os.Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at, openApp(context)), intent);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent);
        }
    }

    // Settings wala time, jaise "9:00 AM"
    static String timeText(Context context) {
        return new SimpleDateFormat("h:mm a", Locale.ENGLISH)
                .format(new Date(timeFor(context, System.currentTimeMillis())));
    }

    private static long timeFor(Context context, long dayMs) {
        int minutes = reminderMinutes(context);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayMs);
        c.set(Calendar.HOUR_OF_DAY, minutes / 60);
        c.set(Calendar.MINUTE, minutes % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // Din ke minute: 540 = 9:00 AM. Purani hour/minute keys ab nahi padhi jaati.
    static int reminderMinutes(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getInt("default_reminder_minutes", 540);
    }

    static void setReminderMinutes(Context context, int minutes) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
                .putInt("default_reminder_minutes", minutes).apply();
        sync(context);
    }

    private static PendingIntent alarmIntent(Context context, long id) {
        Intent intent = new Intent(context, Reminders.class)
                .setAction(ALARM)
                .putExtra("id", id);
        return PendingIntent.getBroadcast(context, (int) id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (TEST.equals(intent.getAction())) {
            show(context, 0, "Test 2: alarm", "The Due Proof alarm is working");
            return;
        }
        // Phone restart, app update ya time badalne par alarm dobara lagao
        if (!ALARM.equals(intent.getAction())) {
            sync(context);
            return;
        }
        DueDb.Due d;
        try (DueDb db = new DueDb(context)) {
            d = db.get(intent.getLongExtra("id", 0));
        }
        // Delete, paid ya aage ki date ho gayi ho to kuch mat dikhao
        if (d == null || d.paid || !d.reminder || d.dueMs == 0
                || timeFor(context, d.dueMs) > System.currentTimeMillis() + 60000) return;
        notifyDue(context, d);
    }

    // Har due date ka reminder ek hi baar
    private static void notifyDue(Context context, DueDb.Due d) {
        android.content.SharedPreferences sent =
                context.getSharedPreferences("sent", Context.MODE_PRIVATE);
        String key = String.valueOf(d.id);
        if (sent.getLong(key, 0) == d.dueMs
                || !context.getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            return;
        }
        String amount = NumberFormat.getCurrencyInstance(new Locale("en", "IN"))
                .format(d.paise / 100.0);
        show(context, (int) d.id, d.title, amount + (d.receive ? " to receive" : " to pay"));
        sent.edit().putLong(key, d.dueMs).apply();
    }

    private static PendingIntent openApp(Context context) {
        return PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private static void show(Context context, int id, String title, String text) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Due reminders",
                NotificationManager.IMPORTANCE_HIGH));
        manager.notify(id, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .build());
    }
}