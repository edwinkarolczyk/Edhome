package com.edhome.desktop;

import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class DesktopUpdateCheckTest {
    @Test void offersOnlyNumericallyNewerWindowsBeta() throws Exception {
        assertEquals("0.7.0.155",
            DesktopUpdateCheck.fromResponse("0.7.0.99", 200, "0.7.0.155\r\n").orElseThrow());
        assertTrue(DesktopUpdateCheck.fromResponse("0.7.0.155", 200, "0.7.0.155").isEmpty());
        assertTrue(DesktopUpdateCheck.fromResponse("0.7.1.1", 200, "0.7.0.999").isEmpty());
    }

    @Test void errorsNeverBecomeUpdateOffers() {
        for (String invalid : new String[]{"", "0.7.0", "0.7.0.0155", "-1.0.0.0",
                "0.7.0.155\n0.7.0.156", "<html>error</html>", "0.7.0.999999999", " ".repeat(65)}) {
            assertThrows(IOException.class,
                () -> DesktopUpdateCheck.fromResponse("0.7.0.154", 200, invalid));
        }
        assertThrows(IOException.class,
            () -> DesktopUpdateCheck.fromResponse("0.7.0.154", 404, "0.7.0.155"));
    }

    @Test void shortReleaseUpgradesLegacyInstallationAndKeepsNumericOrdering() throws Exception {
        assertEquals("0.99.0.0", DesktopUpdateCheck.fromResponse("0.7.0.158", 200, "0.99.0.0").orElseThrow());
        assertTrue(DesktopUpdateCheck.fromResponse("0.99.0.0", 200, "0.7.0.158").isEmpty());
        assertEquals("1.0.0.0", DesktopUpdateCheck.fromResponse("0.99.0.0", 200, "1.0.0.0").orElseThrow());
        assertEquals("0.99", DesktopUpdateCheck.displayVersion("0.99.0.0"));
        assertEquals("1.00", DesktopUpdateCheck.displayVersion("1.0.0.0"));
        assertEquals("1.09", DesktopUpdateCheck.displayVersion("1.9.0.0"));
        assertEquals("0.7.0.158", DesktopUpdateCheck.displayVersion("0.7.0.158"));
    }
}
