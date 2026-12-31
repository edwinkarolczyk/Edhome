package com.edwinkarolczyk.edhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Only the audible reminder channel uses this tone, never the looping task alarm. */
final class NotificationTone {
    private static final String ENABLED = "ordinary_reminder_custom_audio";
    private static final String CUSTOM_CHANNEL = "edhome-task-custom-tone-v1";
    private static final int MAX_BYTES = 6 * 1024 * 1024;
    private static final long MAX_LENGTH_MS = 30_000L;

    private NotificationTone() {}

    private static File audioFile(Context context) {
        return new File(context.getFilesDir(), "notification-tone/selected.audio");
    }

    private static Uri audioUri(Context context) {
        // Keep the URI stable. Android channels don't accept a new sound URI after creation.
        return FileProvider.getUriForFile(context, context.getPackageName() + ".storage.files",
            audioFile(context));
    }

    static boolean selected(Context context) {
        return BetaUpdater.isBeta()
            && TaskNotificationPreferences.prefs(context).getBoolean(ENABLED, false)
            && audioFile(context).isFile();
    }

    static void useSystem(Context context) {
        TaskNotificationPreferences.prefs(context).edit().remove(ENABLED).apply();
    }

    static synchronized void select(Context context, Uri original) throws IOException {
        File destination = audioFile(context);
        File folder = destination.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs())
            throw new IOException("Nie można zapisać dźwięku.");
        // A private staged write leaves the previous selection intact on failure.
        File temporary = File.createTempFile("stage-tone-", ".tmp", context.getFilesDir());
        try {
            try (InputStream input = context.getContentResolver().openInputStream(original);
                    FileOutputStream output = new FileOutputStream(temporary)) {
                if (input == null) throw new IOException("Nie można otworzyć pliku audio.");
                byte[] buffer = new byte[8192];
                int total = 0;
                for (int n; (n = input.read(buffer)) != -1;) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("Plik przekracza 6 MB.");
                    output.write(buffer, 0, n);
                }
                output.getFD().sync();
            }
            validate(temporary);
            if (!temporary.renameTo(destination)) throw new IOException("Nie można zapisać dźwięku.");
            TaskNotificationPreferences.prefs(context).edit().putBoolean(ENABLED, true).apply();
        } finally {
            temporary.delete();
        }
    }

    private static void validate(File file) throws IOException {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(file.getAbsolutePath());
            if (!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                    || "yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))
                throw new IOException("Wybierz plik audio, np. MP3 lub WAV.");
            long duration = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (duration <= 0 || duration > MAX_LENGTH_MS)
                throw new IOException("Dźwięk musi mieć najwyżej 30 sekund.");
        } catch (RuntimeException error) {
            throw new IOException("Nie udało się odczytać tego pliku audio.", error);
        } finally {
            try { metadata.release(); } catch (Exception ignored) {}
        }
    }

    static String audibleChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26 || !selected(context)) return ReminderReceiver.CHANNEL_ID;
        return createOrGetCustomChannel(context);
    }

    @android.annotation.TargetApi(26)
    private static String createOrGetCustomChannel(Context context) {
        NotificationManager manager = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return ReminderReceiver.CHANNEL_ID;
        NotificationChannel base = manager.getNotificationChannel(ReminderReceiver.CHANNEL_ID);
        // Selecting a file never bypasses a channel disabled in Android settings.
        if (base == null || base.getImportance() == NotificationManager.IMPORTANCE_NONE)
            return ReminderReceiver.CHANNEL_ID;
        if (manager.getNotificationChannel(CUSTOM_CHANNEL) == null) {
            NotificationChannel custom = new NotificationChannel(CUSTOM_CHANNEL,
                "Przypomnienia czynności · własny dźwięk", base.getImportance());
            custom.setSound(audioUri(context), new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            custom.enableVibration(base.shouldVibrate());
            long[] vibration = base.getVibrationPattern();
            if (base.shouldVibrate() && vibration != null) custom.setVibrationPattern(vibration);
            custom.enableLights(base.shouldShowLights());
            custom.setLightColor(base.getLightColor());
            custom.setShowBadge(base.canShowBadge());
            custom.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(custom);
        }
        return CUSTOM_CHANNEL;
    }

    static void applyLegacySound(Context context, Notification.Builder builder) {
        if (Build.VERSION.SDK_INT >= 26) return;
        if (selected(context))
            builder.setSound(audioUri(context)).setDefaults(Notification.DEFAULT_VIBRATE);
        else builder.setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
    }
}
