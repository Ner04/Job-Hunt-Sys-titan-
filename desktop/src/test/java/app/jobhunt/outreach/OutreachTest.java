package app.jobhunt.outreach;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.ai.Ai;
import app.jobhunt.app.Stores;
import app.jobhunt.profile.Profile;
import app.jobhunt.tracker.Applications;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OutreachTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path dir;
    private Stores store;
    private Ai off;

    @BeforeEach void open() throws Exception {
        store = new Stores(dir.resolve("a.db"));
        store.profiles.save(new Profile("Asha Rao", "asha@example.com", "+91 98765 43210", "Noida", "https://linkedin.com/in/asha", "", "", List.of("Java", "Kafka"), List.of(new Profile.Work("Acme", "Engineer", "2022-01", "", true, "")), List.of(), List.of(), "Asha.pdf"));
        off = new Ai(store.db, store.profiles, (p, b) -> { throw new AssertionError("nothing may be sent while AI is off"); });
    }
    @AfterEach void shut() throws Exception { store.close(); }

    @Test void readsAPostWithoutAi() throws Exception {
        var r = store.outreach.post("We are hiring a Java Developer at Litware, Noida.\n3+ years. Contract role. Refundable deposit of 500. Mail hr@litware.example, or see https://litware.example/jobs.", off);
        assertEquals(List.of("hr@litware.example"), r.get("emails"));
        assertEquals(List.of("https://litware.example/jobs"), r.get("links"));
        assertEquals("Java Developer", r.get("role"));
        assertEquals("Litware", r.get("company"));
        assertEquals(3, r.get("years"));
        assertEquals(2, ((List<?>) r.get("concerns")).size());
        assertTrue(((String) r.get("body")).endsWith("Regards,\nAsha Rao\n+91 98765 43210\nhttps://linkedin.com/in/asha"));
    }

    @Test void aNoteFitsWhatLinkedInAllows() throws Exception {
        var b = JSON.createObjectNode().put("person", "Dev Shah").put("company", "C".repeat(150)).put("title", "T".repeat(150)).put("length", "note");
        assertTrue(((String) store.outreach.referral(b, off).get("body")).length() <= 300);
    }

    @Test void recordsOneMessageAndRemindsAboutIt() throws Exception {
        JsonNode b = JSON.createObjectNode().put("kind", "referral").put("to", "").put("who", "Dev").put("company", "Litware").put("body", "Hi").put("follow", 4);
        store.outreach.send(b, null);
        assertEquals(1, ((List<?>) store.outreach.all().get("sent")).size());
        assertEquals(0, store.outreach.all().get("today"));
        assertEquals("Follow up with Dev at Litware", store.reminders.all().getFirst().get("title"));
        assertThrows(IllegalArgumentException.class, () -> store.outreach.send(JSON.createObjectNode().put("kind", "post").put("to", "a@b.com, c@d.com").put("company", "X").put("title", "Y").put("subject", "s").put("body", "b"), null), "one person at a time");
    }

    @Test void picksTheResumeByItsWords() throws Exception {
        try (var pdf = new org.apache.pdfbox.pdmodel.PDDocument()) {
            var page = new org.apache.pdfbox.pdmodel.PDPage();
            pdf.addPage(page);
            try (var c = new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page)) { c.beginText(); c.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 10); c.newLineAtOffset(40, 700); c.showText("Asha Rao, asha@example.com. Software engineer with Java, Kafka and SQL, working on payments since 2022 at Acme in Noida."); c.endText(); }
            pdf.save(dir.resolve("resume.pdf").toFile());
        }
        store.resumes.add("Payments.pdf", "payments, fintech", Files.readAllBytes(dir.resolve("resume.pdf")));
        assertThrows(IllegalArgumentException.class, () -> store.resumes.add("x.pdf", "a", "nope".getBytes()));
        var job = new HashMap<String, Object>(Map.of("id", 5, "company", "Acme", "title", "Payments Engineer", "description", ""));
        assertEquals("Payments.pdf", store.resumes.pick(job).sendAs());
        job.put("title", "Search Engineer");
        job.put("description", "Our customers include payments firms.");
        assertEquals("Asha.pdf", store.resumes.pick(job).sendAs(), "one mention is not enough");
        store.resumes.choose(5, 1L);
        assertEquals("Payments.pdf", store.resumes.pick(job).sendAs());
        store.resumes.remove(1);
        assertEquals("Asha.pdf", store.resumes.pick(job).sendAs(), "a removed resume falls back to the main one");
    }

    @Test void warnsWhenOneCompanyIsFull() throws Exception {
        store.settings.save(JSON.readValue(JSON.writeValueAsString(app.jobhunt.common.TestRules.RULES).replace("\"caps\":{\"Amazon\":10}", "\"caps\":{\"Amazon\":2}"), app.jobhunt.common.Settings.class));
        for (String t : List.of("A", "B")) store.applications.add(new HashMap<>(Map.of("company", "Amazon India", "title", t)), false);
        assertThrows(Applications.Duplicate.class, () -> store.applications.add(new HashMap<>(Map.of("company", "Amazon", "title", "C")), false));
        assertNull(store.applications.full("Amazonia", 0));
        store.applications.add(new HashMap<>(Map.of("company", "Amazon", "title", "C", "channel", "referral")), true);
        assertEquals("C", store.insights.likely().getFirst().get("title"), "a referral comes first");
    }
}
