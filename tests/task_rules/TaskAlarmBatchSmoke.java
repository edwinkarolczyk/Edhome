package com.edwinkarolczyk.edhome;

public final class TaskAlarmBatchSmoke {
    private static void check(boolean value, String detail) {
        if (!value) throw new AssertionError(detail);
    }

    public static void main(String[] args) {
        TaskAlarmBatch batch = new TaskAlarmBatch();
        check(batch.join(1, "Pralka", "2026-12-12|14:00|0"), "first rings");
        check(!batch.join(2, "Ogród", "2026-12-12|14:00|0"), "second shares first sound");
        check(!batch.join(2, "Ogród", "2026-12-12|14:00|0"), "duplicate does not restart");
        check(batch.snapshot().size() == 2, "one card per task");
        check(!batch.remove(1, "2026-12-11|14:00|0"), "stale action cannot mute current task");
        check(batch.remove(1, null), "completion removes first task");
        check(batch.snapshot().get(0).id == 2, "completion keeps the other task");
        check(batch.remove(2, "2026-12-12|14:00|0") && batch.isEmpty(), "last task stops sound");
        check(batch.join(3, "Stół", "2026-12-12|14:05|0"), "next independent session rings");
        check(TaskAlarmBatch.MAX_RINGING_MS == 600_000L, "10 minute limit");
        batch.clear();
        check(batch.isEmpty(), "mute/timeout clears active group");

        long start = 1_000_000L;
        long snooze = ReminderRules.snoozeDeadline(start, 15);
        check(snooze == start + 900_000L, "15 minute snooze");
        check(ReminderRules.resumeSnoozeAt(start + 60_000L, snooze) == snooze,
            "replanning cannot shorten snooze");
        check(ReminderRules.resumeSnoozeAt(snooze + 10_000L, snooze) == snooze + 11_000L,
            "elapsed snooze restored after reboot");
        check(ReminderRules.snoozeDeadline(start, 0) == start + 60_000L, "minimum");
        check(ReminderRules.snoozeDeadline(start, 200) == start + 7_200_000L, "maximum");
        System.out.println("PASS: group, individual completion, timeout and persisted snooze timing");
    }
}
