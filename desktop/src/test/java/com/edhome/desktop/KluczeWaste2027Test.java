package com.edhome.desktop;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KluczeWaste2027Test {
    @Test void regionalScheduleIncludesSpecialCollectionsAndJuneException() {
        var entries = KluczeWaste2027.schedule();
        assertEquals(81, entries.size());
        assertEquals(2, entries.stream().filter(e -> e.label().startsWith("Gabaryty")).count());
        assertTrue(entries.stream().anyMatch(e -> e.fraction().equals("other")
            && e.label().startsWith("Gabaryty") && e.pickup().equals(LocalDate.of(2027, 9, 30))));
        assertTrue(entries.stream().anyMatch(e -> e.fraction().equals("mixed")
            && e.pickup().equals(LocalDate.of(2027, 6, 14))));
        assertFalse(entries.stream().anyMatch(e -> e.pickup().equals(LocalDate.of(2027, 6, 15))));
        assertEquals(LocalDate.of(2027, 1, 4), entries.get(0).pickup());
        assertEquals(LocalDate.of(2027, 1, 3), entries.get(0).pickup().minusDays(1));
    }
}
