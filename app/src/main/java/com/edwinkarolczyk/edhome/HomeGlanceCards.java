package com.edwinkarolczyk.edhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Stable local keys for the optional, read-only Start dock. */
final class HomeGlanceCards {
    private static final List<String> KEYS = Collections.unmodifiableList(
        Arrays.asList("projects", "today", "overdue", "shopping", "waste"));

    private HomeGlanceCards() {}

    static List<String> keys() { return KEYS; }

    static String label(String key) {
        switch(key) {
            case "projects": return "Aktywne projekty";
            case "today": return "Na dziś";
            case "overdue": return "Zaległe";
            case "shopping": return "Zakupy";
            case "waste": return "Wystaw odpady";
            default: throw new IllegalArgumentException(key);
        }
    }

    static List<String> decode(String value) {
        if(value==null) return new ArrayList<>(KEYS.subList(0,3));
        List<String> cards=new ArrayList<>();
        for(String key:value.split(","))
            if(KEYS.contains(key)&&!cards.contains(key)) cards.add(key);
        return cards;
    }

    static List<String> select(List<String> cards,String key,boolean visible) {
        List<String> updated=new ArrayList<>(cards);
        if(!KEYS.contains(key))return updated;
        if(!visible)updated.remove(key);
        else if(!updated.contains(key))updated.add(key);
        return updated;
    }

    static List<String> move(List<String> cards,String key,int offset) {
        List<String> updated=new ArrayList<>(cards);
        int from=updated.indexOf(key);
        int to=from+offset;
        if(from>=0&&to>=0&&to<updated.size())Collections.swap(updated,from,to);
        return updated;
    }

    static int step(int index,int direction,int size) {
        return size<2?0:Math.floorMod(index+direction,size);
    }
}
