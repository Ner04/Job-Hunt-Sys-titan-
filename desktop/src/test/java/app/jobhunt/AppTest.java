package app.jobhunt;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppTest {
    private static final Settings RULES = new Settings(5, 4.0, List.of("engineer", "developer"), List.of("staff", "intern"), List.of("india", "pune"), Map.of("java", 4, "sql", 1), true, "09:00", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    @TempDir Path dir;
    private Store store;

    @BeforeEach void open() throws Exception { store = new Store(dir.resolve("t.db")); store.saveSettings(RULES); }
    @AfterEach void shut() throws Exception { store.close(); }

    private static Job job(String id, String title, String place, String text) { return new Job("greenhouse", "acme", id, "Acme", title, place, "https://x", text, "2026-12-01"); }
    private long only(String view) throws Exception { var l = store.jobs(view, ""); assertEquals(1, l.size()); return ((Number) l.getFirst().get("id")).longValue(); }

    @Test void filtersJobsAndSaysWhy() {
        var none = Set.<String>of();
        assertEquals("new", Matcher.judge(job("1", "Java Engineer", "Pune", "3+ years of experience in Java"), RULES, none).status());
        assertEquals("Asks for 7+ years", Matcher.judge(job("1", "Java Engineer", "Pune", "7–12 years of experience"), RULES, none).reason());
        assertEquals("Outside your locations", Matcher.judge(job("1", "Java Engineer", "Indianapolis", ""), RULES, none).reason());
        assertEquals("new", Matcher.judge(job("1", "Internal Tools Engineer", "Pune", ""), RULES, none).status());
        assertEquals(0, Matcher.judge(job("1", "Engineer", "Pune", "JavaScript"), RULES, none).score());
        assertNull(Matcher.minYears("We are 25 years old. Our team has 12 years of combined experience."));
    }
    @Test void judgesTheChances() {
        assertEquals("good", Matcher.fit("Engineer", 3, 4)); assertEquals("stretch", Matcher.fit("Engineer", 5, 4));
        assertEquals("long", Matcher.fit("Engineer", 7, 4)); assertEquals("stretch", Matcher.fit("Lead Engineer", 3, 4)); assertEquals("unknown", Matcher.fit("Engineer", null, 4));
    }
    @Test void neverAppliesTwiceUnnoticed() throws Exception {
        store.saveBoard("greenhouse", "acme", List.of(job("1", "Java Engineer", "Pune", "")), RULES);
        store.mark(only("matches"), "applied", null, null, false);
        assertThrows(Store.Duplicate.class, () -> store.add(Map.of("company", "ACME", "title", "java engineer"), false));
        store.saveBoard("greenhouse", "acme", List.of(job("1", "Java Engineer", "Pune", ""), job("2", "Java Engineer", "Pune", "")), RULES);
        assertEquals(0, store.jobs("matches", "").size());
        assertEquals("applied", store.job(only("tracker")).get("status"));
    }
    @Test void mailUpdatesTheRightApplication() throws Exception {
        store.add(Map.of("company", "Postman", "title", "Engineer", "channel", "linkedin"), false);
        store.saveMail("k1", LocalDateTime.now(), "ops@postman.com", "Your application", new MailRules.Found("rejected", "Postman", "", "company", false, 1, null));
        assertTrue(store.mailSeen("k1"));
        store.handleMail(((Number) store.inbox().getFirst().get("id")).longValue(), "accept", null);
        assertEquals("rejected", store.job(only("tracker")).get("status"));
        assertEquals(0, store.inbox().size());
    }
    @Test void oneApplicationFromTwoEmails() throws Exception {
        store.saveMail("a", LocalDateTime.now(), "no-reply@acme.com", "Thanks", new MailRules.Found("applied", "Acme", "", "company", false, 1, null));
        store.saveMail("b", LocalDateTime.now(), "jobs-noreply@linkedin.com", "Sent", new MailRules.Found("applied", "Acme", "Engineer 2", "linkedin", false, 1, null));
        assertEquals(1, store.addAllFromMail());
        assertEquals("Engineer 2", store.job(only("tracker")).get("title"));
    }
    @Test void remindsOncePerStage() throws Exception {
        store.addTask("Send referral", "promise", LocalDateTime.now().plusHours(20).toString(), null);
        assertEquals(1, store.dueReminders().size()); assertEquals(0, store.dueReminders().size());
        store.changeTask(((Number) store.tasks().getFirst().get("id")).longValue(), null, true, LocalDateTime.now().plusHours(2).toString());
        assertEquals(1, store.dueReminders().size());
        store.changeTask(((Number) store.tasks().getFirst().get("id")).longValue(), true, false, null);
        assertEquals(0, store.dueReminders().size());
    }
    @Test void aSecondEmailMovesTheSameReminder() throws Exception {
        var due = LocalDateTime.now().plusDays(3).withNano(0);
        store.saveMail("a", LocalDateTime.now(), "x@t.co", "Finish", new MailRules.Found("unfinished", "Acme", "", "company", false, 1, null));
        store.saveMail("b", LocalDateTime.now(), "x@t.co", "Reminder", new MailRules.Found("unfinished", "Acme", "", "company", false, 1, due));
        assertEquals(1, store.tasks().size()); assertEquals(due.toString(), store.tasks().getFirst().get("due"));
    }
    @Test void exportComesBackTheSame() throws Exception {
        store.add(Map.of("company", "A, \"B\" Ltd", "title", "=Engineer", "applied_on", "2026-12-20", "channel", "naukri", "notes", "line1\nline2"), false);
        String csv = store.exportCsv();
        assertTrue(csv.contains("'=Engineer"), "must not run as a formula in Excel");
        try (var other = new Store(dir.resolve("other.db"))) {
            other.importCsv(csv);
            var j = other.jobs("tracker", "").getFirst();
            assertEquals("A, \"B\" Ltd", j.get("company")); assertEquals("=Engineer", j.get("title")); assertEquals("line1\nline2", j.get("notes")); assertEquals("naukri", j.get("channel")); assertEquals("2026-12-20", j.get("applied_on"));
        }
    }
    @Test void backupIsACompleteCopy() throws Exception {
        store.add(Map.of("company", "Acme", "title", "Engineer"), false);
        store.backup(dir.resolve("b")); store.backup(dir.resolve("b"));
        try (var copy = new Store(dir.resolve("b").resolve("jobhunt-" + LocalDate.now() + ".db"))) { assertEquals(1, copy.jobs("tracker", "").size()); }
    }
    @Test void comparesVersions() {
        assertTrue(Main.isNewer("1.10.0", "1.9.2")); assertFalse(Main.isNewer("1.0.0", "1.0.0")); assertFalse(Main.isNewer("1.0", "1.0.1")); assertFalse(Main.isNewer("<b>9", "1.0.0"));
    }
    @Test void problemReportsHidePersonalDetails() { assertEquals("mail from (email) in ~/x", Problem.clean("mail from a.b@c.co.in in /Users/asha/x", "/Users/asha")); }
    @Test void boardTextIsPlain() { assertEquals("Java & SQL\n• 4+ years", Boards.text("&lt;p&gt;Java &amp;amp; SQL&lt;/p&gt;&lt;ul&gt;&lt;li&gt;4+ years&lt;/li&gt;&lt;/ul&gt;")); }
}
