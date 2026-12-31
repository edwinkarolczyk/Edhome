package com.edwinkarolczyk.edhome;

import android.app.Notification;
import androidx.core.app.NotificationCompat;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.widget.RemoteViews;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/** Beta-only persistent ringing for a task with a selected reminder time. */
public final class TaskAlarmService extends Service {
    static final String ACTION_START = "com.edwinkarolczyk.edhome.START_TASK_ALARM";
    static final String ACTION_TEST = "com.edwinkarolczyk.edhome.START_TEST_TASK_ALARM";
    static final String CHANNEL = "edhome-task-alarm-ringing-v1";
    private static final int NOTIFICATION_ID = 7138;
    private static TaskAlarmService active;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TaskAlarmBatch ringingTasks = new TaskAlarmBatch();
    private final Runnable timeout = () -> {
        DiagnosticLog.event("TASK_ALARM_AUTO_STOP_10MIN");
        finishBatch(); // The individual task cards stay in the notification shade.
    };
    private long activeTestDue;
    private final Runnable testTimeout = () -> {
        if (activeTestDue != 0L) finishBatch();
    };
    private MediaPlayer player;
    private Vibrator vibrator;

    @Override public void onCreate() {
        super.onCreate();
        active = this;
    }

    // These are called on the app's main thread; never start a stopped foreground
    // service to dismiss a notification. A completed task must not mute siblings.
    static void removeTask(long id, String occurrence) {
        if (active == null || !active.ringingTasks.remove(id, occurrence)) return;
        if (active.ringingTasks.isEmpty()) active.finishBatch();
        else active.updateNotification();
    }

    static void muteAll() {
        if (active != null) active.finishBatch();
    }

    static void stopTest(long due) {
        if (active != null && due != 0L && active.activeTestDue == due)
            active.finishBatch();
    }

    private void startTest(long due) {
        if (!ringingTasks.isEmpty()) {
            DiagnosticLog.event("TASK_ALARM_TEST_SKIPPED_REAL_ALARM");
            return;
        }
        if (!TimedAlarmTest.timely(due)) {
            if (activeTestDue == 0L) acknowledgeAndStop();
            return;
        }
        activeTestDue = due;
        handler.removeCallbacks(testTimeout);
        createSilentChannel();
        startForeground(NOTIFICATION_ID, new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_edhome).setContentTitle("EDHOME • alarm testowy")
            .setContentText("Test zakończy się sam po 12 sekundach.")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Wycisz test",
                TimedAlarmTest.stopAction(this, due)).build());
        handler.postDelayed(testTimeout, TimedAlarmTest.RING_MS);
        startRinging();
        DiagnosticLog.event("TASK_ALARM_TEST_RINGING_STARTED");
    }

    private void acknowledgeAndStop() {
        createSilentChannel();
        startForeground(NOTIFICATION_ID, new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_edhome).setContentTitle("EDHOME").build());
        finishBatch();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_TEST.equals(intent.getAction())) {
            startTest(intent.getLongExtra(TimedAlarmTest.DUE, 0L));
            return START_NOT_STICKY;
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            finishBatch();
            return START_NOT_STICKY;
        }
        long taskId = intent.getLongExtra("task_id", -1L);
        String occurrence = intent.getStringExtra("occurrence");
        String title = intent.getStringExtra("task_title");
        if (title == null || title.trim().isEmpty()) title = "Czynność";
        if (taskId <= 0 || occurrence == null || !ReminderReceiver.shouldRing(this, taskId, occurrence)) {
            // A stale task must not interrupt a currently running test.
            if (ringingTasks.isEmpty() && activeTestDue == 0L) acknowledgeAndStop();
            return START_NOT_STICKY;
        }
        // Real alarms always have priority, even while a test sound is playing.
        if (activeTestDue != 0L) {
            activeTestDue = 0L;
            handler.removeCallbacks(testTimeout);
            stopPlayback();
        }
        boolean first = ringingTasks.join(taskId, title, occurrence);
        createSilentChannel();
        if (first) {
            startForeground(NOTIFICATION_ID, buildNotification());
            handler.postDelayed(timeout, TaskAlarmBatch.MAX_RINGING_MS);
            startRinging();
            DiagnosticLog.event("TASK_ALARM_RINGING_STARTED", "task=" + taskId);
        } else {
            updateNotification();
            DiagnosticLog.event("TASK_ALARM_BATCH_JOIN", "task=" + taskId);
        }
        return START_NOT_STICKY;
    }

    private void updateNotification() {
        NotificationManager manager = (NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    private void finishBatch() {
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(testTimeout);
        activeTestDue = 0L;
        ringingTasks.clear();
        stopPlayback();
        stopForeground(true);
        stopSelf();
    }

    private void createSilentChannel() { ensureSilentChannel(this); }

    static void ensureSilentChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null || manager.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL,
            "Aktywny alarm czynności", NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        List<TaskAlarmBatch.Entry> entries = ringingTasks.snapshot();
        TaskAlarmBatch.Entry first = entries.get(0);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL);
        RemoteViews expanded = new RemoteViews(getPackageName(),
            R.layout.notification_task_alarm_snooze);
        ArrayList<String> names = new ArrayList<>();
        for (TaskAlarmBatch.Entry entry : entries) names.add(entry.title);
        int count = names.size();
        String title = count == 1 ? first.title : count + " czynności";
        String detail = count == 1 ? first.title : android.text.TextUtils.join(
            " • ", names.subList(0, Math.min(3, count))) + (count > 3 ? " …" : "");
        expanded.setTextViewText(R.id.task_alarm_title, detail + " — alarm dzwoni");
        expanded.setTextViewText(R.id.task_alarm_snooze_label, count == 1
            ? "Odłóż alarm:" : "Drzemka dla: " + first.title);
        int[] minutes = new int[]{5, 10, 15, 30, 60};
        int[] buttonIds = new int[]{R.id.task_snooze_5, R.id.task_snooze_10,
            R.id.task_snooze_15, R.id.task_snooze_30, R.id.task_snooze_60};
        for (int i = 0; i < minutes.length; i++) {
            expanded.setOnClickPendingIntent(buttonIds[i],
                ReminderReceiver.snoozeAction(this, first.id, first.occurrence, minutes[i]));
        }
        expanded.setOnClickPendingIntent(R.id.task_alarm_mute,
            ReminderReceiver.muteAllAction(this));
        return builder.setSmallIcon(R.drawable.ic_edhome)
            .setContentTitle("EDHOME • ALARM")
            .setContentText(title + " — rozwiń, aby wyciszyć lub odłożyć")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true).setAutoCancel(false)
            .setCustomBigContentView(expanded)
            .build();
    }

    private void startRinging() {
        stopPlayback();
        Uri customSound = TaskNotificationPreferences.customSound(this);
        playSound(customSound == null ? TaskNotificationPreferences.defaultAlarmSound() : customSound,
            customSound != null);
        if (!TaskNotificationPreferences.prefs(this)
                .getBoolean(TaskNotificationPreferences.ALARM_VIBRATION, true)) return;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager = (VibratorManager)getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            vibrator = manager == null ? null : manager.getDefaultVibrator();
        } else vibrator = (Vibrator)getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            long[] pattern = new long[]{0, 700, 500, 700, 900};
            try {
                if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                else vibrator.vibrate(pattern, 0);
            } catch (Exception error) { DiagnosticLog.error("TASK_ALARM_VIBRATION", error); }
        }
    }

    private void playSound(Uri sound, boolean fallback) {
        if (sound == null) return;
        try {
            MediaPlayer candidate = new MediaPlayer();
            player = candidate;
            TaskNotificationPreferences.setAlarmSource(candidate, this, sound);
            candidate.setOnPreparedListener(ready -> {
                if (player != ready || (!isTestRinging() && ringingTasks.isEmpty())) return;
                try {
                    player.setLooping(true);
                    player.start();
                } catch (IllegalStateException error) {
                    DiagnosticLog.error("TASK_ALARM_AUDIO", error);
                    recoverSound(ready, fallback);
                }
            });
            candidate.setOnErrorListener((failed, what, extra) -> {
                DiagnosticLog.event("TASK_ALARM_AUDIO_FAILED", "code=" + what);
                recoverSound(failed, fallback);
                return true;
            });
            candidate.prepareAsync();
        } catch (Exception error) {
            DiagnosticLog.error("TASK_ALARM_AUDIO", error);
            recoverSound(player, fallback);
        }
    }

    private boolean isTestRinging() { return activeTestDue != 0L; }

    private void recoverSound(MediaPlayer failed, boolean fallback) {
        if (player != failed) return;
        releasePlayer();
        if (fallback && (isTestRinging() || !ringingTasks.isEmpty()))
            playSound(TaskNotificationPreferences.defaultAlarmSound(), false);
    }

    private void releasePlayer() {
        MediaPlayer current = player;
        player = null;
        if (current != null) {
            try { current.release(); } catch (Exception ignored) {}
        }
    }

    private void stopPlayback() {
        releasePlayer();
        if (vibrator != null) {
            try { vibrator.cancel(); } catch (Exception ignored) {}
            vibrator = null;
        }
    }

    @Override public void onDestroy() {
        if (active == this) active = null;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(testTimeout);
        activeTestDue = 0L;
        stopPlayback();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
