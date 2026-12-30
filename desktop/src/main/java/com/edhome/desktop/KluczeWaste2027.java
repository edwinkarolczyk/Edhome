package com.edhome.desktop;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Rejon II, page 2 of the municipality's published 2027 schedule. */
final class KluczeWaste2027 {
    static final String SOURCE = "https://gmina-klucze.pl/attch/article_attch-275-14252-1797605593.pdf#page=2";
    record Entry(String fraction, String label, LocalDate pickup) {}
    static List<Entry> schedule() {
        List<Entry> entries = new ArrayList<>();
        add(entries, "mixed", "Zmieszane", "4 1 1 5,19 4,18 1,14 5,19 2,16 6,20 4,18 2 1");
        add(entries, "plastic", "Metale i tworzywa", "4 1 1 5 4 1 5 2 6 4 2 1");
        add(entries, "paper", "Papier", "4 1 1 5 4 1 5 2 6 4 2 1");
        add(entries, "glass", "Szkło", "18 15 15 19 18 14 19 16 20 18 16 14");
        add(entries, "bio", "Bio", "18 15 15 5,19 4,18 1,14 5,19 2,16 6,20 4,18 16 14");
        add(entries, "other", "Popiół", "18 15 15 - - - - - - - 16 14");
        add(entries, "other", "Gabaryty, elektroodpady, tekstylia i opony", "- - - 29 - - - - 30 - - -");
        entries.sort(Comparator.comparing(Entry::pickup));
        return List.copyOf(entries);
    }

    private static void add(List<Entry> entries, String fraction, String label, String dates) {
        String[] months = dates.split(" ");
        for (int i = 0; i < months.length; i++) {
            if ("-".equals(months[i])) continue;
            for (String day : months[i].split(","))
                entries.add(new Entry(fraction, label, LocalDate.of(2027, i + 1, Integer.parseInt(day))));
        }
    }
}
