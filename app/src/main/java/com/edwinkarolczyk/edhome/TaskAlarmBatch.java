package com.edwinkarolczyk.edhome;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** State for one ringing session; new tasks do not restart its sound or timer. */
final class TaskAlarmBatch {
    static final long MAX_RINGING_MS = 10L * 60L * 1000L;
    static final class Entry {
        final long id;
        final String title, occurrence;
        Entry(long id, String title, String occurrence) {
            this.id = id;
            this.title = title;
            this.occurrence = occurrence;
        }
    }

    private final LinkedHashMap<Long, Entry> entries = new LinkedHashMap<>();
    boolean join(long id, String title, String occurrence) {
        boolean first = entries.isEmpty();
        entries.put(id, new Entry(id, title, occurrence));
        return first;
    }

    boolean remove(long id, String occurrence) {
        Entry current = entries.get(id);
        if (current == null || (occurrence != null
                && !occurrence.equals(current.occurrence))) return false;
        entries.remove(id);
        return true;
    }

    boolean isEmpty() { return entries.isEmpty(); }
    void clear() { entries.clear(); }
    List<Entry> snapshot() { return new ArrayList<>(entries.values()); }
}
