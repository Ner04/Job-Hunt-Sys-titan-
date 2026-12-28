package app.jobhunt.app;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MainTest {
    @Test void comparesVersions() {
        assertTrue(Main.isNewer("1.10.0", "1.9.2")); assertFalse(Main.isNewer("1.0.0", "1.0.0")); assertFalse(Main.isNewer("1.0", "1.0.1")); assertFalse(Main.isNewer("<b>9", "1.0.0"));
    }

    @Test void problemReportsHidePersonalDetails() { assertEquals("mail from (email) in ~/x", Problem.clean("mail from a.b@c.co.in in /Users/asha/x", "/Users/asha")); }
}
