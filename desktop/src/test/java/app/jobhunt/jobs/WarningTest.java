package app.jobhunt.jobs;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WarningTest {
    @Test void warnsAboutSuspiciousListings() {
        assertNotNull(Matcher.warning("Pay a joining fee of 500"));
        assertNotNull(Matcher.warning("Send your CV to hr.hiring@gmail.com"));
        assertNull(Matcher.warning("We never ask for money. You will build our security training platform."));
    }
}
