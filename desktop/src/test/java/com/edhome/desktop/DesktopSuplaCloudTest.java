package com.edhome.desktop;

import java.io.IOException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DesktopSuplaCloudTest {
    @Test void onlyBaseHttpsAddress() {
        assertEquals("https://svr1.supla.org", DesktopSuplaCloud.server("HTTPS://SVR1.SUPLA.ORG:443/"));
        for (String invalid : new String[]{"http://supla.org", "https://a@supla.org",
                "https://supla.org/api", "https://supla.org/?token=x", "https://supla.org/#x"})
            assertThrows(IllegalArgumentException.class, () -> DesktopSuplaCloud.server(invalid));
    }
    @Test void parseTypedValuesAndHideOfflineTemperature() throws Exception {
        var received = Instant.parse("2026-12-30T08:03:00Z");
        var result = DesktopSuplaCloud.parse("""
            {"channels":[{"id":11,"caption":"Bufor","state":{"temperature":32.5,"connected":true}},
            {"id":12,"state":{"temperature":"44","connected":false,"on":true}},
            {"id":13,"state":{"temperature":"NaN","on":false}},{"id":11},{"id":"oops"}]}
            """, received);
        assertEquals(received, result.receivedAt());
        assertEquals(3, result.channels().size());
        assertEquals(32.5, result.channels().get(0).visibleTemperature());
        assertNull(result.channels().get(1).visibleTemperature());
        assertNull(result.channels().get(2).visibleTemperature());
        assertEquals(Boolean.FALSE, result.channels().get(2).on());
    }
    @Test void emptyAndMalformedDoNotInventReadings() throws Exception {
        assertTrue(DesktopSuplaCloud.parse("[]", Instant.now()).channels().isEmpty());
        assertThrows(IOException.class, () -> DesktopSuplaCloud.parse("{", Instant.now()));
        assertThrows(IOException.class, () -> DesktopSuplaCloud.parse("{}", Instant.now()));
    }
}
