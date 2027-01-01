package com.edwinkarolczyk.edhome;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only daily breakdown of actual timer intervals, including work across midnight. */
final class ProjectWorkTimeline {
    static final class Task {
        final String title;
        long millis;
        Task(String title) { this.title = title; }
    }

    static final class Day {
        final LocalDate date;
        final Map<Long, Task> tasks = new LinkedHashMap<>();
        long millis;
        Day(LocalDate date) { this.date = date; }
    }

    final List<Day> days = new ArrayList<>();
    private final long[] boundaries;
    private final long now;

    ProjectWorkTimeline(long now, ZoneId zone, int dayCount) {
        this.now = now;
        dayCount = dayCount == 30 ? 30 : 7;
        boundaries = new long[dayCount + 1];
        LocalDate first = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .minusDays(dayCount - 1L);
        for (int i = 0; i <= dayCount; i++) {
            LocalDate date = first.plusDays(i);
            boundaries[i] = date.atStartOfDay(zone).toInstant().toEpochMilli();
            if (i < dayCount) days.add(new Day(date));
        }
    }

    long start() { return boundaries[0]; }

    void add(long taskId, String title, long start, Long end) {
        long left = Math.max(start, start());
        long right = end == null ? now : Math.min(end, now);
        if (right <= left) return;
        for (int i = 0; i < days.size(); i++) {
            long length = Math.min(right, boundaries[i + 1]) - Math.max(left, boundaries[i]);
            if (length <= 0L) continue;
            Day day = days.get(i);
            Task task = day.tasks.get(taskId);
            if (task == null) {
                task = new Task(title);
                day.tasks.put(taskId, task);
            }
            task.millis += length;
            day.millis += length;
        }
    }
}
