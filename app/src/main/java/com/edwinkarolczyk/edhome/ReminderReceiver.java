package com.edwinkarolczyk.edhome;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Calendar;

/**
 * Opt-in reminders. Legacy tasks use a daily inexact 08:00 alarm; tasks with
 * custom time get one inexact alarm per task/occurrence. No exact-alarm permission
 * or background network is required. A completed/edited task cannot send a
 * stale old alarm because both the ID and occurrence fingerprint are checked.
 */
public final class ReminderReceiver extends BroadcastReceiver {
    private static final String ACTION_REMIND =
        "com.edwinkarolczyk.edhome.REMIND_TASKS";
    private static final String ACTION_TASK =
        "com.edwinkarolczyk.edhome.REMIND_SINGLE_TASK";
    private static final String ACTION_PLAN =
        "com.edwinkarolczyk.edhome.CHECK_TASK_PLANNING";
    private static final String ACTION_DISMISS_ALERT =
        "com.edwinkarolczyk.edhome.DISMISS_TASK_ALERT";
    private static final String ACTION_SNOOZE_ALERT =
        "com.edwinkarolczyk.edhome.SNOOZE_TASK_ALERT";
    private static final String ACTION_MUTE_ALL =
        "com.edwinkarolczyk.edhome.MUTE_ALL_TASK_ALARMS";
    private static final String SILENT_CHANNEL = "edhome-task-alarm-cards-v1";
    private static final String DAILY_GROUP = "edhome-daily-task-reminders";
    private static final int DAILY_SUMMARY_ID = 7127;
    private static final String TEST_TAG = "edhome-notification-test";
    private static final String TEST_GROUP = "edhome-test-task-reminders";
    // Receiver and foreground service run on the same main thread/process.
    private static final java.util.Map<Long, String> pendingRings = new java.util.HashMap<>();
    static final String CHANNEL_ID = "edhome-task-due-alert-v3";
    private static final int ALARM_ID = 7125;
    private static final int PLAN_ALARM_ID = 7126;
    private static final String DATABASE = "edhome-beta-preview.db";

    /** Osobna pozycja powiadomienia dla każdej czynności standardowej. */
    private static final class DailyTask {
        final long id;
        final String title;
        final boolean project;
        final boolean overdue;
        DailyTask(long id,String title,boolean project,boolean overdue) {
            this.id=id;
            this.title=title==null?"Czynność":title;
            this.project=project;
            this.overdue=overdue;
        }
    }

    private static PendingIntent alertAction(Context context, String action,
            long taskId, String occurrence, int offset) {
        Intent intent = new Intent(context, ReminderReceiver.class)
            .setAction(action).putExtra("task_id", taskId)
            .setData(android.net.Uri.parse("edhome://reminder/control/" + taskId
                + "/" + android.net.Uri.encode(occurrence == null ? "" : occurrence)));
        if (occurrence != null) intent.putExtra("occurrence", occurrence);
        return PendingIntent.getBroadcast(context, requestCode(taskId) + offset,
            intent, PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
    }

    static PendingIntent snoozeAction(Context context, long id, String occurrence, int minutes) {
        Intent intent = new Intent(context, ReminderReceiver.class)
            .setAction(ACTION_SNOOZE_ALERT)
            .setData(android.net.Uri.parse("edhome://reminder/snooze/" + id + "/" + minutes
                + "/" + android.net.Uri.encode(occurrence)))
            .putExtra("task_id", id).putExtra("occurrence", occurrence)
            .putExtra("snooze_minutes", minutes);
        return PendingIntent.getBroadcast(context, requestCode(id), intent,
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
    }

    static PendingIntent muteAllAction(Context context) {
        return PendingIntent.getBroadcast(context, 7139,
            new Intent(context, ReminderReceiver.class).setAction(ACTION_MUTE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
    }

    static boolean shouldRing(Context context, long id, String occurrence) {
        if (!occurrence.equals(pendingRings.get(id))) return false;
        pendingRings.remove(id);
        return prefs(context).getBoolean("reminders_enabled", false);
    }

    static void stopTaskReminder(Context context, long id) {
        pendingRings.remove(id);
        TaskAlarmService.removeTask(id, null);
        clearSnooze(prefs(context).edit(), id).apply();
        NotificationManager notifications = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (notifications != null) notifications.cancel("edhome-task-" + id, ALARM_ID);
    }

    private static PendingIntent completeAction(Context context, long taskId) {
        Intent intent = new Intent(context, MainActivity.class)
            .setAction("com.edwinkarolczyk.edhome.COMPLETE_TASK_FROM_REMINDER")
            .setData(android.net.Uri.parse("edhome://reminder/complete/" + taskId))
            .putExtra("task_id", taskId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, requestCode(taskId) + 1,
            intent, PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
    }

    private static void addTaskActions(Context context, Notification.Builder builder,
            long taskId, String occurrence) {
        builder.setOngoing(true).setAutoCancel(false)
            .addAction(android.R.drawable.checkbox_on_background, "✓ Wykonane",
                completeAction(context, taskId))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Wyłącz alarm",
                alertAction(context, ACTION_DISMISS_ALERT, taskId, occurrence, 2));
        if (occurrence != null)
            builder.addAction(android.R.drawable.ic_lock_idle_alarm, "Drzemka 5 min",
                snoozeAction(context, taskId, occurrence, 5));
    }

    private static void applyReminderGroup(Notification.Builder builder,
            boolean grouped, String key, boolean summary) {
        if (!grouped || Build.VERSION.SDK_INT < 24) return;
        builder.setGroup(key).setGroupSummary(summary);
        if (Build.VERSION.SDK_INT >= 26)
            builder.setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY);
    }

    static void ensureNotificationChannels(NotificationManager notifications) {
        LegacyCompat.ensureAudibleChannel(notifications, CHANNEL_ID,
            "Przypomnienia czynności • dźwięk i wibracje");
        LegacyCompat.ensureChannel(notifications, SILENT_CHANNEL,
            "Karty czynności (bez dodatkowego dźwięku)", NotificationManager.IMPORTANCE_LOW,
            "Dźwięk odtwarza alarm lub podsumowanie.", true, false, true);
    }

    /** Test uses the actual task channels but never reads or writes real tasks. */
    static boolean postNotificationTest(Context context, int count) {
        NotificationManager manager = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || !LegacyCompat.notificationsEnabled(manager)) return false;
        ensureNotificationChannels(manager);
        if (!LegacyCompat.channelEnabled(manager, CHANNEL_ID)) return false;
        for (int id = 0; id <= 2; id++) manager.cancel(TEST_TAG, id);
        boolean grouped = TaskNotificationPreferences.groupDaily(context, count);
        for (int id = 1; id <= count; id++)
            postTestCard(context, manager, id, grouped, false,
                "EDHOME • powiadomienie testowe " + id);
        if (grouped) postTestCard(context, manager, 0, true, true,
            "EDHOME • 2 powiadomienia testowe");
        return true;
    }

    private static void postTestCard(Context context, NotificationManager manager,
            int id, boolean grouped, boolean summary, String title) {
        boolean audible = !grouped || summary;
        Notification.Builder builder = LegacyCompat.notificationBuilder(context,
                audible ? CHANNEL_ID : SILENT_CHANNEL)
            .setSmallIcon(R.drawable.ic_edhome).setContentTitle(title)
            .setContentText("Test ustawień. Nie dotyczy prawdziwych czynności.")
            .setVisibility(Notification.VISIBILITY_PRIVATE);
        applyReminderGroup(builder, grouped, TEST_GROUP, summary);
        if (Build.VERSION.SDK_INT < 26 && audible)
            builder.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        if (Build.VERSION.SDK_INT >= 26) builder.setTimeoutAfter(60_000L);
        manager.notify(TEST_TAG, id, builder.build());
    }

    private static void notifyDailyTask(Context context,
            NotificationManager notifications,DailyTask task, boolean grouped) {
        // String tag utrzymuje unikalność także dla dużych SQLite id.
        Intent destination=new Intent(context,MainActivity.class)
            .setAction("com.edwinkarolczyk.edhome.OPEN_REMINDER_TASK")
            .setData(android.net.Uri.parse("edhome://reminder/task/"+task.id))
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                |Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("open_task_id",task.id);
        PendingIntent open=PendingIntent.getActivity(context,requestCode(task.id),
            destination,PendingIntent.FLAG_UPDATE_CURRENT
                |LegacyCompat.immutableFlag());
        Notification.Builder builder=LegacyCompat.notificationBuilder(context,
                grouped ? SILENT_CHANNEL : CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_edhome)
            .setContentTitle("EDHOME • "+task.title)
            .setContentText(task.overdue
                ?"Zaległa czynność • dotknij, aby otworzyć"
                :task.project?"Czynność projektu • dotknij, aby otworzyć"
                    :"Czynność na dziś • dotknij, aby otworzyć")
            .setStyle(new Notification.BigTextStyle().bigText(task.title))
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX);
        applyReminderGroup(builder, grouped, DAILY_GROUP, false);
        if (!grouped && Build.VERSION.SDK_INT < 26)
            builder.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        addTaskActions(context, builder, task.id, null);
        if(task.project && !ProjectWorkNotification.isActive(context,task.id))
            builder.addAction(android.R.drawable.ic_media_play,"▶ Start",
                ProjectWorkNotification.startAction(context,task.id));
        notifications.notify("edhome-task-"+task.id,ALARM_ID,builder.build());
    }

    private static void notifyDailySummary(Context context, NotificationManager notifications,
            int count, String names) {
        Intent list = new Intent(context, MainActivity.class)
            .setAction("com.edwinkarolczyk.edhome.OPEN_DAILY_TASK_LIST")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("open_task_reminder_list", true);
        PendingIntent open = PendingIntent.getActivity(context, DAILY_SUMMARY_ID, list,
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
        Notification.Builder summary = LegacyCompat.notificationBuilder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_edhome)
            .setContentTitle("EDHOME • czynności do wykonania: " + count)
            .setStyle(new Notification.BigTextStyle().bigText(names))
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true);
        applyReminderGroup(summary, true, DAILY_GROUP, true);
        if (Build.VERSION.SDK_INT < 26)
            summary.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        notifications.notify(DAILY_SUMMARY_ID, summary.build());
    }

    private static void notifyPlanning(Context context,
            NotificationManager notifications,int proposed,int missing,boolean silent) {
        Intent destination=new Intent(context,MainActivity.class)
            .setAction("com.edwinkarolczyk.edhome.OPEN_TASK_PLANNING")
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                |Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("open_overdue_plan",true);
        PendingIntent open=PendingIntent.getActivity(context,PLAN_ALARM_ID+10,
            destination,PendingIntent.FLAG_UPDATE_CURRENT
                |LegacyCompat.immutableFlag());
        Notification notification=LegacyCompat.notificationBuilder(context,silent ? SILENT_CHANNEL : CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_edhome)
            .setContentTitle("EDHOME • propozycje terminów")
            .setContentText("Nowe terminy: "+proposed
                +" • wskaż wykonawcę: "+missing)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build();
        notifications.notify(PLAN_ALARM_ID,notification);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
            "edhome_beta_prefs", Context.MODE_PRIVATE);
    }

    private static int requestCode(long id) {
        return 100000 + (int) (id % 900000);
    }

    private static PendingIntent taskIntent(Context context, long id, int flags,
            String fingerprint) {
        Intent intent = new Intent(context, ReminderReceiver.class)
            .setAction(ACTION_TASK).putExtra("task_id", id);
        if (fingerprint != null)
            intent.putExtra("occurrence", fingerprint);
        return PendingIntent.getBroadcast(context, requestCode(id), intent,
            flags | LegacyCompat.immutableFlag());
    }

    static void cancelTask(Context context, long taskId) {
        AlarmManager manager = (AlarmManager) context.getSystemService(
            Context.ALARM_SERVICE);
        PendingIntent pending = taskIntent(context, taskId,
            PendingIntent.FLAG_NO_CREATE, null);
        if (pending != null) {
            if (manager != null) manager.cancel(pending);
            pending.cancel();
        }
    }

    private static SharedPreferences.Editor clearSnooze(SharedPreferences.Editor editor, long id) {
        return editor.remove("reminder_snooze_until_" + id).remove("reminder_snooze_key_" + id);
    }

    private static long snoozeUntil(SharedPreferences pref, long id, String occurrence) {
        return occurrence.equals(pref.getString("reminder_snooze_key_" + id, ""))
            ? pref.getLong("reminder_snooze_until_" + id, 0L) : 0L;
    }

    private static String fingerprint(String due, String hhmm, int lead) {
        return due + "|" + hhmm + "|" + lead;
    }

    private static long epoch(LocalDateTime when) {
        return when.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static void scheduleCustom(Context context, AlarmManager manager,
            SharedPreferences pref, long id, String due, String hhmm,
            int lead, LocalDateTime now) {
        if (due == null || hhmm == null || !ReminderRules.validTime(hhmm)
                || !ReminderRules.allowedLead(lead)) return;
        LocalDate dueDay;
        LocalDateTime requested;
        try {
            dueDay = LocalDate.parse(due);
            requested = ReminderRules.target(due, hhmm, lead,
                pref.getString("quiet_hours_start", QuietHoursRules.DEFAULT_START),
                pref.getString("quiet_hours_end", QuietHoursRules.DEFAULT_END));
        } catch (Exception invalid) {
            DiagnosticLog.event("REMINDER_INVALID_TASK");
            return;
        }
        String occurrence = fingerprint(due, hhmm, lead);
        long snooze = snoozeUntil(pref, id, occurrence);
        // Keep explicit snoozes even for overdue tasks. Never rearm a fired
        // occurrence merely to defer it; the absolute snooze deadline wins.
        if (snooze == 0L && (dueDay.isBefore(now.toLocalDate().minusDays(1))
                || occurrence.equals(pref.getString("reminder_fired_" + id, "")))) return;
        LocalDateTime when = snooze != 0L
            ? LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(
                ReminderRules.resumeSnoozeAt(epoch(now), snooze)), ZoneId.systemDefault())
            : requested.isAfter(now) ? requested : now.plusMinutes(1);
        when = ReminderRules.nextAllowed(when,
            pref.getString("quiet_hours_start", QuietHoursRules.DEFAULT_START),
            pref.getString("quiet_hours_end", QuietHoursRules.DEFAULT_END));
        PendingIntent pending = taskIntent(context, id,
            PendingIntent.FLAG_UPDATE_CURRENT, occurrence);
        // Inexact delivery: Android may delay it, e.g. Doze or battery saving.
        LegacyCompat.setExactOrInexactWhileIdle(context, manager,
            AlarmManager.RTC_WAKEUP, epoch(when), pending);
    }

    static void schedule(Context context) {
        // Active Project timers are independent from the reminder toggle.
        ProjectWorkNotification.restoreActive(context);
        // Vehicle and PayCheck reminders have their own scheduling rules.
        VehicleReminderReceiver.schedule(context);
        PaycheckBudgetReminderReceiver.schedule(context);
        FrostReminderReceiver.schedule(context);
        StorageHomeReminderReceiver.schedule(context);
        AlarmManager manager = (AlarmManager) context.getSystemService(
            Context.ALARM_SERVICE);
        if (manager == null) return;
        Intent intent = new Intent(context, ReminderReceiver.class)
            .setAction(ACTION_REMIND);
        PendingIntent daily = PendingIntent.getBroadcast(context, ALARM_ID,
            intent, PendingIntent.FLAG_UPDATE_CURRENT
                | LegacyCompat.immutableFlag());
        manager.cancel(daily);
        Intent planningIntent=new Intent(context,ReminderReceiver.class)
            .setAction(ACTION_PLAN);
        PendingIntent evening=PendingIntent.getBroadcast(context,PLAN_ALARM_ID,
            planningIntent,PendingIntent.FLAG_UPDATE_CURRENT
                |LegacyCompat.immutableFlag());
        manager.cancel(evening);
        SharedPreferences pref = prefs(context);
        java.io.File file = context.getDatabasePath(DATABASE);
        if (file.isFile()) {
            try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
                 Cursor tasks = database.rawQuery(
                    "SELECT id,due_date,remind_time,reminder_lead_days,done "
                    + "FROM tasks WHERE remind_time IS NOT NULL", null)) {
                LocalDateTime now = LocalDateTime.now();
                while (tasks.moveToNext()) {
                    long id = tasks.getLong(0);
                    cancelTask(context, id);
                    if (pref.getBoolean("reminders_enabled", false)
                            && tasks.getInt(4) == 0) {
                        scheduleCustom(context, manager, pref, id,
                            tasks.isNull(1) ? null : tasks.getString(1),
                            tasks.getString(2), tasks.getInt(3), now);
                    }
                }
            } catch (Exception problem) {
                DiagnosticLog.error("REMINDER_RESCHEDULE", problem);
            }
        }
        if (!pref.getBoolean("reminders_enabled", false)) {
            pendingRings.clear();
            TaskAlarmService.muteAll();
            return;
        }
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, 8);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= System.currentTimeMillis())
            next.add(Calendar.DAY_OF_MONTH, 1);
        // Jeśli 08:00 wypada w ciszy nocnej, zaczekaj do jej końca.
        // Codzienne przypomnienie nie może zostać pominięte bez śladu.
        String quietStart = pref.getString("quiet_hours_start",
            QuietHoursRules.DEFAULT_START);
        String quietEnd = pref.getString("quiet_hours_end",
            QuietHoursRules.DEFAULT_END);
        if (!QuietHoursRules.validWindow(quietStart, quietEnd)) {
            quietStart = QuietHoursRules.DEFAULT_START;
            quietEnd = QuietHoursRules.DEFAULT_END;
        }
        LocalDateTime planned = LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(next.getTimeInMillis()),
            ZoneId.systemDefault());
        next.setTimeInMillis(epoch(ReminderRules.nextAllowed(
            planned, quietStart, quietEnd)));
        manager.setInexactRepeating(AlarmManager.RTC_WAKEUP,
            next.getTimeInMillis(), AlarmManager.INTERVAL_DAY, daily);
        if(BetaUpdater.isBeta()) {
            Calendar night=Calendar.getInstance();
            night.set(Calendar.HOUR_OF_DAY,19);
            night.set(Calendar.MINUTE,0);
            night.set(Calendar.SECOND,0);
            night.set(Calendar.MILLISECOND,0);
            if(night.getTimeInMillis()<=System.currentTimeMillis())
                night.add(Calendar.DAY_OF_MONTH,1);
            LocalDateTime eveningTime=LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(night.getTimeInMillis()),
                ZoneId.systemDefault());
            night.setTimeInMillis(epoch(ReminderRules.nextAllowed(
                eveningTime,quietStart,quietEnd)));
            manager.setInexactRepeating(AlarmManager.RTC_WAKEUP,
                night.getTimeInMillis(),AlarmManager.INTERVAL_DAY,evening);
        }
        DiagnosticLog.event("REMINDER_SCHEDULED");
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || TimedAlarmTest.receive(context, intent)) return;
        String action = intent.getAction();
        if (ACTION_MUTE_ALL.equals(action)) {
            pendingRings.clear();
            TaskAlarmService.muteAll();
            return;
        }
        if (ACTION_DISMISS_ALERT.equals(action)) {
            long id = intent.getLongExtra("task_id", -1L);
            String occurrence = intent.getStringExtra("occurrence");
            if (occurrence != null) {
                if (occurrence.equals(pendingRings.get(id))) pendingRings.remove(id);
                TaskAlarmService.removeTask(id, occurrence);
            }
            DiagnosticLog.event("REMINDER_ALERT_DISMISSED");
            return;
        }
        if (ACTION_SNOOZE_ALERT.equals(action)) {
            long id = intent.getLongExtra("task_id", -1L);
            String occurrence = intent.getStringExtra("occurrence");
            SharedPreferences saved = prefs(context);
            if (id <= 0L || occurrence == null || !saved.getBoolean("reminders_enabled", false)
                    || !occurrence.equals(saved.getString("reminder_fired_" + id, ""))) return;
            AlarmManager manager = (AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) return;
            if (occurrence.equals(pendingRings.get(id))) pendingRings.remove(id);
            TaskAlarmService.removeTask(id, occurrence);
            long until = ReminderRules.snoozeDeadline(System.currentTimeMillis(),
                intent.getIntExtra("snooze_minutes", 5));
            saved.edit().putString("reminder_snooze_key_" + id, occurrence)
                .putLong("reminder_snooze_until_" + id, until).apply();
            PendingIntent pending = taskIntent(context, id,
                PendingIntent.FLAG_UPDATE_CURRENT, occurrence);
            LegacyCompat.setExactOrInexactWhileIdle(context, manager,
                AlarmManager.RTC_WAKEUP, until, pending);
            NotificationManager notifications = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (notifications != null) notifications.cancel("edhome-task-" + id, ALARM_ID);
            DiagnosticLog.event("REMINDER_ALERT_SNOOZED");
            return;
        }
        if (ProjectWorkNotification.ACTION_CHECK.equals(action)) {
            ProjectWorkNotification.handleCheckAction(
                context, intent.getLongExtra("task_id", -1L));
            return;
        }
        if (ProjectWorkNotification.ACTION_DISMISS.equals(action)) {
            ProjectWorkNotification.dismissPaused(context,
                intent.getLongExtra("task_id", -1L));
            return;
        }
        if (ProjectWorkNotification.ACTION_TIMEOUT.equals(action)) {
            ProjectWorkNotification.handleTimeout(context,
                intent.getLongExtra("task_id", -1L),
                intent.getLongExtra("started_at", -1L));
            return;
        }
        if (ProjectWorkNotification.ACTION_START.equals(action)) {
            ProjectWorkNotification.handleStartAction(
                context, intent.getLongExtra("task_id", -1L));
            return;
        }
        if (ProjectWorkNotification.ACTION_STOP.equals(action)) {
            ProjectWorkNotification.handleStopAction(
                context, intent.getLongExtra("task_id", -1L));
            return;
        }
        if (!ACTION_REMIND.equals(action)
                && !ACTION_TASK.equals(action) && !ACTION_PLAN.equals(action)) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                    || Intent.ACTION_TIME_CHANGED.equals(action))
                schedule(context);
            return;
        }
        SharedPreferences pref = prefs(context);
        if (!pref.getBoolean("reminders_enabled", false)) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        java.io.File file = context.getDatabasePath(DATABASE);
        if (!file.isFile()) return;
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        // Never announce within quiet hours even when Android delays an alarm.
        String quietStart = pref.getString("quiet_hours_start",
            QuietHoursRules.DEFAULT_START);
        String quietEnd = pref.getString("quiet_hours_end",
            QuietHoursRules.DEFAULT_END);
        if (!QuietHoursRules.validWindow(quietStart, quietEnd)) {
            quietStart = QuietHoursRules.DEFAULT_START;
            quietEnd = QuietHoursRules.DEFAULT_END;
        }
        if (QuietHoursRules.isQuiet(now, quietStart, quietEnd)) {
            schedule(context);
            return;
        }
        int due = 0;
        int overdue = 0;
        int waste = 0;
        String firedKey = null;
        String firedValue = null;
        long singleTaskId = -1L;
        String singleTaskTitle = "";
        boolean singleProjectTask = false;
        java.util.ArrayList<DailyTask> dailyTasks=new java.util.ArrayList<>();
        StringBuilder dailyTaskNames = new StringBuilder();
        String firstDailyTitle = "";
        long firstDailyTaskId = -1L;
        boolean legacy = ACTION_REMIND.equals(action);
        boolean plannerOnly=ACTION_PLAN.equals(action);
        try (SQLiteDatabase database = SQLiteDatabase.openDatabase(
                file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            if (legacy) {
                // Daily digest is independent of customized on-time alerts.
                // Overdue personalized tasks still appear on later days.
                // Alarm uruchamia się około 08:00. Warunek godziny 09:00
                // blokował wszystkie powiadomienia, które dotarły punktualnie.
                if (today.toString().equals(
                        pref.getString("reminder_legacy_day", ""))) return;
                try (Cursor tasks = database.rawQuery(
                        "SELECT id,task_kind,remind_time,due_date,title,project_id FROM tasks "
                        + "WHERE done=0 AND due_date IS NOT NULL AND due_date<=? "
                        + "ORDER BY due_date ASC,id DESC",
                        new String[]{today.toString()})) {
                    while (tasks.moveToNext()) {
                        if (!tasks.isNull(2) && !tasks.getString(3).equals(
                                today.toString())) {
                            if (today.toString().equals(pref.getString(
                                    "reminder_custom_day_" + tasks.getLong(0),
                                    ""))) continue;
                        } else if (!tasks.isNull(2)) continue;
                        due++;
                        dailyTasks.add(new DailyTask(tasks.getLong(0),
                            tasks.getString(4),!tasks.isNull(5),
                            tasks.getString(3).compareTo(today.toString())<0));
                        if(firstDailyTaskId<0L) {
                            firstDailyTaskId=tasks.getLong(0);
                            firstDailyTitle=tasks.getString(4);
                        }
                        if(due<=5) {
                            if(dailyTaskNames.length()>0)dailyTaskNames.append("\n");
                            dailyTaskNames.append("• ").append(tasks.getString(4));
                        }
                        if (tasks.getString(3).compareTo(today.toString()) < 0)
                            overdue++;
                        if ("waste".equals(tasks.getString(1))) waste++;
                    }
                }
            } else if(!plannerOnly) {
                long id = intent.getLongExtra("task_id", -1L);
                String expected = intent.getStringExtra("occurrence");
                if (id < 0 || expected == null) return;
                try (Cursor task = database.rawQuery(
                        "SELECT due_date,remind_time,reminder_lead_days,"
                        + "task_kind,title,project_id FROM tasks "
                        + "WHERE id=? AND done=0",
                        new String[]{Long.toString(id)})) {
                    if (!task.moveToFirst() || task.isNull(0)
                            || task.isNull(1)) return;
                    String taskDue = task.getString(0);
                    String time = task.getString(1);
                    int lead = task.getInt(2);
                    String actual = fingerprint(taskDue, time, lead);
                    long snooze = snoozeUntil(pref, id, actual);
                    if (!expected.equals(actual)
                            || (snooze == 0L && expected.equals(pref.getString(
                                "reminder_fired_" + id, "")))) return;
                    if (snooze > epoch(now)) return; // A stale delivery must not shorten a snooze.
                    if (ReminderRules.target(taskDue, time, lead,
                            quietStart, quietEnd).isAfter(now)) {
                        schedule(context);
                        return;
                    }
                    due = 1;
                    waste = "waste".equals(task.getString(3)) ? 1 : 0;
                    singleTaskId = id;
                    singleTaskTitle = task.isNull(4) ? "" : task.getString(4);
                    singleProjectTask = !task.isNull(5);
                    firedKey = "reminder_fired_" + id;
                    firedValue = actual;
                }
            }
        } catch (Exception problem) {
            DiagnosticLog.error("REMINDER_DATABASE", problem);
            return;
        }
        // Każdego ranka i wieczoru nowe terminy szukane są lokalnie.
        // Nie zapisujemy dat bez wyboru przez domownika.
        SmartTaskPlanner.PlanningOverview planning=null;
        boolean planningTick=(legacy||plannerOnly)&&BetaUpdater.isBeta();
        boolean planningFresh=false;
        if(planningTick) {
            try(SQLiteDatabase planner=SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY)) {
                planning=SmartTaskPlanner.planningOverview(planner);
                planningFresh=planning.actionable()
                    &&!planning.digest.equals(pref.getString(
                        "task_planner_last_notice",""));
                DiagnosticLog.event("TASK_PLANNING_SCAN",
                    "morning="+legacy+" suggested="+planning.suggested
                        +" missing="+planning.needsAssignee);
            } catch(Exception problem) {
                DiagnosticLog.error("TASK_PLANNING_SCAN",problem);
            }
        }
        if((plannerOnly&&!planningFresh)||(due==0&&!planningFresh)) {
            if(legacy)pref.edit().putString("reminder_legacy_day",
                today.toString()).apply();
            return;
        }
        if (!legacy && singleProjectTask
                && ProjectWorkNotification.isActive(context, singleTaskId)) {
            ProjectWorkNotification.showActive(context, singleTaskId);
            clearSnooze(pref.edit(), singleTaskId).putString(firedKey, firedValue)
                .putString("reminder_custom_day_" + singleTaskId,
                    today.toString()).apply();
            DiagnosticLog.event("REMINDER_PROJECT_ALREADY_ACTIVE",
                "task=" + singleTaskId);
            return;
        }
        NotificationManager notifications = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (notifications == null || !LegacyCompat.notificationsEnabled(notifications))
            return;
        ensureNotificationChannels(notifications);
        if(legacy) {
            // Each task keeps its own card and actions. Only the summary alerts.
            boolean grouped = TaskNotificationPreferences.groupDaily(context, dailyTasks.size());
            for(DailyTask task:dailyTasks)notifyDailyTask(context,notifications,task,grouped);
            if(grouped)notifyDailySummary(context,notifications,dailyTasks.size(),
                dailyTaskNames.toString());

            SharedPreferences.Editor saved=pref.edit()
                .putString("reminder_legacy_day",today.toString());
            if(planningFresh&&planning!=null) {
                notifyPlanning(context,notifications,planning.suggested,
                    planning.needsAssignee, grouped);
                saved.putString("task_planner_last_notice",planning.digest);
            }
            saved.apply();
            DiagnosticLog.event("REMINDER_DAILY_PER_TASK",
                "count="+dailyTasks.size());
            return;
        }
        boolean proposalsReady=planning!=null&&planning.suggested>0;
        int missingAssignee=planning==null?0:planning.needsAssignee;
        boolean openOverdue=planningTick&&(
            planningFresh||(legacy&&overdue>0));
        if(proposalsReady)DiagnosticLog.event("TASK_OVERDUE_SUGGESTIONS_READY");
        Intent destination=new Intent(context, MainActivity.class).setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int openCode=plannerOnly ? PLAN_ALARM_ID
            : legacy ? ALARM_ID : requestCode(singleTaskId);
        destination.setAction("com.edwinkarolczyk.edhome.OPEN_REMINDER."+openCode);
        if(plannerOnly || (legacy && due==0 && openOverdue))
            destination.putExtra("open_overdue_plan",true);
        else if(legacy && due==1 && !planningFresh)
            destination.putExtra("open_task_id",firstDailyTaskId);
        else if(legacy && due>0)
            destination.putExtra("open_task_reminder_list",true);
        else if(!legacy && singleTaskId>0)
            destination.putExtra("open_task_id",singleTaskId);
        PendingIntent open = PendingIntent.getActivity(context,openCode,destination,
            PendingIntent.FLAG_UPDATE_CURRENT | LegacyCompat.immutableFlag());
        Intent planningDestination=new Intent(context,MainActivity.class)
            .setAction("com.edwinkarolczyk.edhome.OPEN_TASK_PLANNING")
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("open_overdue_plan",true);
        PendingIntent openPlanning=PendingIntent.getActivity(context,PLAN_ALARM_ID+10,
            planningDestination,PendingIntent.FLAG_UPDATE_CURRENT
                | LegacyCompat.immutableFlag());
        final boolean foundTerms=proposalsReady;
        boolean persistentAlarm = BetaUpdater.isBeta() && !legacy && !plannerOnly
            && singleTaskId > 0 && LegacyCompat.channelEnabled(notifications, CHANNEL_ID);
        Notification.Builder builder = LegacyCompat.notificationBuilder(context,
            persistentAlarm ? SILENT_CHANNEL : CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_edhome)
            .setContentTitle(!legacy && singleTaskId>0
                && !singleTaskTitle.isEmpty()
                    ? "EDHOME • " + singleTaskTitle
                    : "EDHOME • czynności")
            .setContentText(!legacy && singleTaskId>0
                ? (singleProjectTask ? "Czynność projektu • otwórz lub uruchom pomiar"
                    : "Dotknij, aby otworzyć tę czynność")
                : legacy && due>0
                    ? (due==1 ? firstDailyTitle
                        : firstDailyTitle+" • i "+(due-1)+" pozostałych")
                : plannerOnly
                    ? "Nowe terminy: "+(planning==null?0:planning.suggested)
                        +" • wskaż wykonawcę: "+missingAssignee
                    : (overdue > 0
                    ? "Zaległe: " + overdue + " • na dziś: " + (due - overdue)
                        + (foundTerms ? " • znaleziono nowe terminy"
                            : " • sprawdź terminy")
                        + (waste > 0 ? " • odpady: " + waste : "")
                    : (waste > 0
                        ? "Odpady do wystawienia: " + waste
                            + " • pozostałe czynności: " + (due - waste)
                        : "Czynności do wykonania: " + due
                            +(planningFresh?" • sprawdź propozycje":""))))
            .setContentIntent(open)
            .setStyle(legacy && due>0
                ? new Notification.BigTextStyle().bigText(dailyTaskNames.toString()
                    +(due>5 ? "\n… i "+(due-5)+" kolejnych" : ""))
                : new Notification.BigTextStyle().bigText(
                    !legacy && !singleTaskTitle.isEmpty() ? singleTaskTitle
                        : "Dotknij powiadomienia, aby zobaczyć szczegóły."))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setPriority(Notification.PRIORITY_MAX);
        // Akcje z fingerprintem dotyczą wyłącznie pojedynczego alarmu zadania.
        // Digest poranny i komunikat planera nie mają jednego occurrence.
        if (!legacy && !plannerOnly && singleTaskId > 0L)
            addTaskActions(context, builder, singleTaskId, firedValue);
        if (openOverdue)
            builder.addAction(android.R.drawable.ic_menu_today,
                "Znajdź nowe terminy", openPlanning);
        if (!legacy && singleProjectTask)
            builder.addAction(android.R.drawable.ic_media_play,
                "▶ Start", ProjectWorkNotification.startAction(
                    context, singleTaskId));
        if(Build.VERSION.SDK_INT<26 && !persistentAlarm)
            builder.setDefaults(Notification.DEFAULT_SOUND|Notification.DEFAULT_VIBRATE);
        Notification notification = builder.build();
        int notificationId = plannerOnly ? PLAN_ALARM_ID
            : legacy ? ALARM_ID
            : requestCode(intent.getLongExtra("task_id", -1L));
        if(!legacy&&!plannerOnly&&singleTaskId>0) {
            notifications.notify("edhome-task-"+singleTaskId,ALARM_ID,notification);
            // The individual card is silent: the foreground group owns the signal.
            if (persistentAlarm) try {
                pendingRings.put(singleTaskId, firedValue);
                Intent ringing = new Intent(context, TaskAlarmService.class)
                    .setAction(TaskAlarmService.ACTION_START)
                    .putExtra("task_id", singleTaskId)
                    .putExtra("task_title", singleTaskTitle)
                    .putExtra("occurrence", firedValue);
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(ringing);
                else context.startService(ringing);
            } catch (Exception problem) {
                pendingRings.remove(singleTaskId);
                DiagnosticLog.error("TASK_ALARM_SERVICE_START", problem);
                // A background-start restriction must not suppress the reminder.
                Notification.Builder fallback = LegacyCompat.notificationBuilder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_edhome)
                    .setContentTitle("EDHOME • " + singleTaskTitle)
                    .setContentText("Dotknij, aby otworzyć tę czynność")
                    .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setCategory(Notification.CATEGORY_ALARM);
                addTaskActions(context, fallback, singleTaskId, firedValue);
                if (Build.VERSION.SDK_INT < 26)
                    fallback.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
                notifications.notify("edhome-task-"+singleTaskId,ALARM_ID,fallback.build());
            }
        } else notifications.notify(notificationId, notification);
        SharedPreferences.Editor editor = pref.edit();
        if (legacy) editor.putString("reminder_legacy_day", today.toString());
        if (planningFresh && planning!=null)
            editor.putString("task_planner_last_notice",planning.digest);
        if (!legacy && !plannerOnly)
            clearSnooze(editor, singleTaskId).putString(firedKey, firedValue)
                .putString("reminder_custom_day_"
                    + intent.getLongExtra("task_id", -1L), today.toString());
        editor.apply();
        DiagnosticLog.event("REMINDER_DELIVERED");
        // Other pending alarms are already scheduled; do not move a sibling
        // at the same time (or a saved snooze) to now + one minute.
    }
}
