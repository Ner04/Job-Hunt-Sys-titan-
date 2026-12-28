package app.jobhunt.mail;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.TestRules;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MailStoreTest {
    @TempDir Path dir;
    private Stores store;

    @BeforeEach void open() throws Exception { store = new Stores(dir.resolve("t.db")); store.jobs.changeRules(TestRules.RULES); }
    @AfterEach void shut() throws Exception { store.close(); }

    private long only(String view) throws Exception { var l = store.jobs.list(view, ""); assertEquals(1, l.size()); return ((Number) l.getFirst().get("id")).longValue(); }

    @Test void mailUpdatesTheRightApplication() throws Exception {
        store.applications.add(Map.of("company", "Postman", "title", "Engineer", "channel", "linkedin"), false);
        store.mail.save("k1", LocalDateTime.now(), "ops@postman.com", "Your application", new MailRules.Found("rejected", "Postman", "", "company", false, 1, null));
        assertTrue(store.mail.seen("k1"));
        store.mail.handle(((Number) store.mail.inbox().getFirst().get("id")).longValue(), "accept", null);
        assertEquals("rejected", store.applications.job(only("tracker")).get("status"));
        assertEquals(0, store.mail.inbox().size());
    }

    @Test void oneApplicationFromTwoEmails() throws Exception {
        store.mail.save("a", LocalDateTime.now(), "no-reply@acme.com", "Thanks", new MailRules.Found("applied", "Acme", "", "company", false, 1, null));
        store.mail.save("b", LocalDateTime.now(), "jobs-noreply@linkedin.com", "Sent", new MailRules.Found("applied", "Acme", "Engineer 2", "linkedin", false, 1, null));
        assertEquals(1, store.mail.addAll());
        assertEquals("Engineer 2", store.applications.job(only("tracker")).get("title"));
    }

    @Test void aSecondEmailMovesTheSameReminder() throws Exception {
        var due = LocalDateTime.now().plusDays(3).withNano(0);
        store.mail.save("a", LocalDateTime.now(), "x@t.co", "Finish", new MailRules.Found("unfinished", "Acme", "", "company", false, 1, null));
        store.mail.save("b", LocalDateTime.now(), "x@t.co", "Reminder", new MailRules.Found("unfinished", "Acme", "", "company", false, 1, due));
        assertEquals(1, store.reminders.all().size()); assertEquals(due.toString(), store.reminders.all().getFirst().get("due"));
    }
}
