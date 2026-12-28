package app.jobhunt.notification;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.TestRules;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RemindersTest {
    @TempDir Path dir;
    private Stores store;

    @BeforeEach void open() throws Exception { store = new Stores(dir.resolve("t.db")); store.jobs.changeRules(TestRules.RULES); }
    @AfterEach void shut() throws Exception { store.close(); }

    @Test void remindsOncePerStage() throws Exception {
        store.reminders.add("Send referral", "promise", LocalDateTime.now().plusHours(20).toString(), null);
        assertEquals(1, store.reminders.nowDue().size()); assertEquals(0, store.reminders.nowDue().size());
        store.reminders.change(((Number) store.reminders.all().getFirst().get("id")).longValue(), null, true, LocalDateTime.now().plusHours(2).toString());
        assertEquals(1, store.reminders.nowDue().size());
        store.reminders.change(((Number) store.reminders.all().getFirst().get("id")).longValue(), true, false, null);
        assertEquals(0, store.reminders.nowDue().size());
    }
}
