package com.edwinkarolczyk.edhome;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;

/** Device-local one-shot diagnostic, with no task or recurring-reminder state. */
final class TimedAlarmTest {
    private static final String FIRE = "com.edwinkarolczyk.edhome.TEST_TIMED_ALARM";
    private static final String STOP = "com.edwinkarolczyk.edhome.STOP_TEST_TIMED_ALARM";
    static final String DUE = "test_due_elapsed";
    private static final int REQUEST_ID = 9341;
    static final long DELAY_MS = 60_000L;
    static final long RING_MS = 12_000L;

    enum Result { SCHEDULED, NOTIFICATIONS_BLOCKED, EXACT_ACCESS_REQUIRED, UNAVAILABLE }

    private TimedAlarmTest() {}

    static Result schedule(Context context) {
        if (!BetaUpdater.isBeta()) return Result.UNAVAILABLE;
        if (!notificationsAllowed(context)) return Result.NOTIFICATIONS_BLOCKED;
        AlarmManager alarms = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return Result.UNAVAILABLE;
        if (Build.VERSION.SDK_INT >= 31 && !LegacyCompat.canScheduleExactAlarms(context))
            return Result.EXACT_ACCESS_REQUIRED;
        final long due = SystemClock.elapsedRealtime() + DELAY_MS;
        PendingIntent operation = PendingIntent.getBroadcast(context, REQUEST_ID,
            new Intent(context, ReminderReceiver.class).setAction(FIRE).putExtra(DUE, due),
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
        try {
            if (Build.VERSION.SDK_INT >= 23)
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, operation);
            else alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, operation);
            DiagnosticLog.event("TASK_ALARM_TEST_SCHEDULED");
            return Result.SCHEDULED;
        } catch (SecurityException error) {
            operation.cancel();
            return Result.EXACT_ACCESS_REQUIRED;
        }
    }

    private static boolean notificationsAllowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (!LegacyCompat.notificationsEnabled(manager)) return false;
        ReminderReceiver.ensureNotificationChannels(manager);
        return LegacyCompat.channelEnabled(manager, ReminderReceiver.CHANNEL_ID)
            && LegacyCompat.channelEnabled(manager, TaskAlarmService.CHANNEL);
    }

    static boolean receive(Context context, Intent intent) {
        String action = intent.getAction();
        if (STOP.equals(action)) {
            TaskAlarmService.stopTest(intent.getLongExtra(DUE, 0L));
            return true;
        }
        if (!FIRE.equals(action)) return false;
        long due = intent.getLongExtra(DUE, 0L);
        if (BetaUpdater.isBeta() && timely(due) && notificationsAllowed(context)) {
            DiagnosticLog.event("TASK_ALARM_TEST_DELIVERED");
            try {
                LegacyCompat.startForegroundService(context,
                    new Intent(context, TaskAlarmService.class)
                        .setAction(TaskAlarmService.ACTION_TEST).putExtra(DUE, due));
            } catch (RuntimeException error) {
                DiagnosticLog.error("TASK_ALARM_TEST_SERVICE_START", error);
            }
        } else DiagnosticLog.event("TASK_ALARM_TEST_SKIPPED");
        return true;
    }

    static boolean timely(long due) {
        long now = SystemClock.elapsedRealtime();
        return due > 0L && now >= due && now - due <= 120_000L;
    }

    static PendingIntent stopAction(Context context, long due) {
        return PendingIntent.getBroadcast(context, REQUEST_ID,
            new Intent(context, ReminderReceiver.class).setAction(STOP)
                .setData(Uri.parse("edhome://test-alarm/" + due)).putExtra(DUE, due),
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
    }
}
