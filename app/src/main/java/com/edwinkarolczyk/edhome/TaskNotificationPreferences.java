package com.edwinkarolczyk.edhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import java.io.IOException;

/** Local to this Android device; file permissions aren't portable between devices. */
final class TaskNotificationPreferences {
    static final String GROUP_DAILY = "task_notifications_group_daily";
    static final String ALARM_VIBRATION = "task_alarm_vibration";
    static final String ALARM_SOUND = "task_alarm_custom_sound_uri";

    private TaskNotificationPreferences() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("edhome_beta_prefs", Context.MODE_PRIVATE);
    }

    static boolean groupDaily(Context context, int count) {
        return BetaUpdater.isBeta() && count > 1 && prefs(context).getBoolean(GROUP_DAILY, true);
    }

    static Uri customSound(Context context) {
        String value = prefs(context).getString(ALARM_SOUND, "");
        return value.isEmpty() ? null : Uri.parse(value);
    }

    static AudioAttributes alarmAttributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    }

    static void setAlarmSource(MediaPlayer player, Context context, Uri sound) throws IOException {
        player.setAudioAttributes(alarmAttributes());
        if (sound == null) throw new IOException("No alarm sound");
        player.setDataSource(context, sound);
    }

    static Uri defaultAlarmSound() {
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return sound != null ? sound : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
    }
}
