package com.edwinkarolczyk.edhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Stable keys for the three top-level graphite project cards. */
final class ProjectCardOrder {
    private static final List<String> DEFAULT = Arrays.asList("search", "progress", "budget");
    private ProjectCardOrder() { }

    static String key(long projectId) { return "project_card_order_v1_" + projectId; }

    static List<String> decode(String value) {
        List<String> result = new ArrayList<>();
        if (value != null) {
            for (String id : value.split(","))
                if (DEFAULT.contains(id) && !result.contains(id)) result.add(id);
        }
        for (String id : DEFAULT) if (!result.contains(id)) result.add(id);
        return result;
    }

    static boolean move(List<String> order, String source, String target) {
        int from = order.indexOf(source);
        int to = order.indexOf(target);
        if (from < 0 || to < 0 || from == to) return false;
        order.remove(from);
        order.add(to, source);
        return true;
    }
}
