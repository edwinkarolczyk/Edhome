"""Source-level contract for task notification settings and isolated test delivery."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/edwinkarolczyk/edhome"
main = (src / "MainActivity.java").read_text()
receiver = (src / "ReminderReceiver.java").read_text()
service = (src / "TaskAlarmService.java").read_text()
prefs = (src / "TaskNotificationPreferences.java").read_text()

assert '"NFC i skan","Powiadomienia","Połączenia"' in main
assert 'settingsChoice("notification_tests"' in main
for button in ("Wyślij powiadomienie testowe", "Wyślij 2 powiadomienia testowe",
               "Wybierz własny plik audio", "Odsłuchaj alarm", "Grupuj przypomnienia dzienne"):
    assert button in main
assert 'settingsYesNo(notifications,"Grupuj przypomnienia dzienne",\n                    TaskNotificationPreferences.GROUP_DAILY,true,null)' in main
assert 'count > 1 && prefs(context).getBoolean(GROUP_DAILY, true)' in prefs
assert 'boolean grouped = TaskNotificationPreferences.groupDaily(context, dailyTasks.size());' in receiver
assert 'planning.needsAssignee, grouped);' in receiver
assert 'silent ? SILENT_CHANNEL : NotificationTone.audibleChannel(context)' in receiver
assert 'Notification.GROUP_ALERT_SUMMARY' in receiver
test = receiver.split('static boolean postNotificationTest',1)[1].split('private static void notifyDailyTask',1)[0]
assert 'LegacyCompat.notificationsEnabled(manager)' in test
assert 'LegacyCompat.channelEnabled(manager, NotificationTone.audibleChannel(context))' in test
assert 'TaskNotificationPreferences.groupDaily(context, count)' in test
assert 'audible ? NotificationTone.audibleChannel(context) : SILENT_CHANNEL' in test
assert 'manager.notify(TEST_TAG, id, builder.build())' in test
assert 'applyReminderGroup(builder, grouped, TEST_GROUP, summary)' in test
for forbidden in ['schedule(', 'completeAction(', 'snoozeAction(', 'getWritableDatabase', 'pendingRings']:
    assert forbidden not in test
assert 'Intent.ACTION_OPEN_DOCUMENT' in main
assert 'takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)' in main
assert 'void onPause() {\n        stopTaskAlarmPreview();' in main
assert 'TaskNotificationPreferences.setAlarmSource' in main and 'TaskNotificationPreferences.setAlarmSource' in service
assert 'recoverSound(MediaPlayer failed, boolean fallback)' in service
assert 'if (player != failed) return;' in service
assert 'fallback && (isTestRinging() || !ringingTasks.isEmpty())' in service
assert 'TaskNotificationPreferences.ALARM_VIBRATION, true' in service
assert 'task_alarm_custom_sound_uri' not in (src / "DataBackup.java").read_text()
timed = (src / "TimedAlarmTest.java").read_text()
assert 'Sprawdź alarm za minutę' in main
assert 'DELAY_MS = 60_000L' in timed and 'RING_MS = 12_000L' in timed
assert 'setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP' in timed
assert 'Build.VERSION.SDK_INT >= 31 && !LegacyCompat.canScheduleExactAlarms(context)' in timed
assert 'TimedAlarmTest.receive(context, intent)' in receiver
assert 'stopTest(intent.getLongExtra(DUE, 0L))' in timed
assert 'active.activeTestDue == due' in service
assert 'if (!ringingTasks.isEmpty()) {\n            DiagnosticLog.event("TASK_ALARM_TEST_SKIPPED_REAL_ALARM")' in service
assert service.index('if (activeTestDue != 0L) {', service.index('long taskId = intent')) < service.index('boolean first = ringingTasks.join')
assert 'handler.postDelayed(testTimeout, TimedAlarmTest.RING_MS)' in service
assert all(term not in timed for term in ('getDatabasePath', 'getSharedPreferences', 'snoozeAction', 'stopTaskReminder'))
tone = (src / "NotificationTone.java").read_text()
assert 'Wybierz plik dźwięku powiadomień' in main
assert 'NotificationTone.select(context,sound)' in main
assert 'NotificationTone.useSystem(this)' in main
assert 'private static final String CUSTOM_CHANNEL = "edhome-task-custom-tone-v1"' in tone
assert 'FileProvider.getUriForFile(context, context.getPackageName()' in tone
assert 'base.getImportance() == NotificationManager.IMPORTANCE_NONE' in tone
assert 'manager.getNotificationChannel(CUSTOM_CHANNEL) == null' in tone
assert 'validate(temporary)' in tone and tone.index('validate(temporary)') < tone.index('temporary.renameTo(destination)')
assert 'NotificationTone' not in service and 'NotificationTone' not in timed
paths = (root / "app/src/main/res/xml/storage_file_paths.xml").read_text()
assert 'name="notification_tone" path="notification-tone/"' in paths
assert 'ordinary_reminder_custom_audio' not in (src / "DataBackup.java").read_text()
print("Task notification settings, source selection, grouped delivery and isolated tests: PASS")
