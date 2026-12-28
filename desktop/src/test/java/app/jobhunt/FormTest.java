package app.jobhunt;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FormTest {
    @TempDir Path dir;
    private static final Profile ME = new Profile("Asha Devi Rao", "a@x.com", "+91 98765 43210", "Noida", "https://linkedin.com/in/asha", "https://github.com/asha", "", List.of("Java"),
            List.of(new Profile.Work("Northwind", "Engineer", "2023-08", "")), List.of(), "asha.pdf");

    private static Form.Question q(String name, String label, String kind, String... options) { return new Form.Question(name, label, true, kind, List.of(options)); }
    private Settings settings() throws Exception { try (var s = new Store(dir.resolve("t.db"))) { return s.settings(); } }

    @Test void readsTheQuestionsAGreenhouseFormAsks() throws Exception {
        var list = Form.parse(new ObjectMapper().readTree("""
                {"questions":[{"label":"First Name","required":true,"fields":[{"name":"first_name","type":"input_text","values":[]}]},
                 {"label":"Resume/CV","required":true,"fields":[{"name":"resume","type":"input_file"},{"name":"resume_text","type":"textarea"}]},
                 {"label":"Visa?","required":true,"fields":[{"name":"question_1","type":"multi_value_single_select","values":[{"label":"Yes","value":1},{"label":"No","value":0}]}]},
                 {"label":"Tools","required":false,"fields":[{"name":"question_2[]","type":"multi_value_multi_select","values":[{"label":"Kafka","value":7}]}]}],
                 "location_questions":[{"label":"Location","required":true,"fields":[{"name":"location","type":"input_text"}]},{"label":"Latitude","fields":[{"name":"latitude","type":"input_hidden"}]}],
                 "compliance":[{"type":"eeoc","questions":[{"label":"Gender","required":false,"fields":[{"name":"gender","type":"multi_value_single_select","values":[{"label":"Male","value":"1"}]}]}]}],"demographic_questions":null}"""));
        assertEquals(List.of("first_name", "resume", "question_1", "question_2", "location", "gender"), list.stream().map(Form.Question::name).toList());
        assertEquals(List.of("text", "file", "one", "many", "text", "one"), list.stream().map(Form.Question::kind).toList());
        assertEquals(List.of("Yes", "No"), list.get(2).options());
    }

    @Test void fillsInOnlyWhatTheProfileSaysForCertain() {
        assertEquals("Asha", Form.fromProfile(q("first_name", "First Name", "text"), ME));
        assertEquals("Rao", Form.fromProfile(q("last_name", "Last Name", "text"), ME));
        assertEquals("https://linkedin.com/in/asha", Form.fromProfile(q("question_9", "LinkedIn Profile", "text"), ME));
        assertEquals("Northwind", Form.fromProfile(q("question_9", "Current Company", "text"), ME));
        assertNull(Form.fromProfile(q("question_9", "Website", "text"), ME), "nothing to say, so the person is asked");
        assertNull(Form.fromProfile(q("question_9", "Which city would you like to work in?", "text"), ME));
        assertNull(Form.fromProfile(q("question_9", "Have you ever worked at the company in your LinkedIn profile?", "text"), ME));
    }

    @Test void asksAgainWhenAnOldAnswerMayNotFit() throws Exception {
        var s = settings();
        assertTrue(Form.askAgain(q("q", "Have you worked with us before?", "one"), s));
        assertTrue(Form.askAgain(q("q", "Why do you want to change jobs?", "long"), s));
        assertTrue(Form.askAgain(q("q", "Expected CTC", "text"), s));
        assertTrue(Form.askAgain(q("q", "What are your pronouns?", "text"), s));
        assertFalse(Form.askAgain(q("q", "What is your notice period?", "text"), s));
    }

    @Test void sameQuestionInOtherWords() {
        assertEquals(Form.key("What is your notice period?"), Form.key("Notice Period (in days)*"));
        assertEquals(Form.key("Expected CTC in LPA"), Form.key("What are your salary expectations?"));
        assertEquals("current salary", Form.key("What is your current annual CTC?"));
        assertNotEquals(Form.key("Are you allowed to work in India?"), Form.key("Are you allowed to work in the UK?"));
        assertFalse(Form.key("Is the salary range for this role fine with you?").endsWith(" salary"));
    }

    @Test void choosesOnlyFromWhatIsOffered() {
        var visa = q("q", "Visa?", "one", "Yes", "No, not now");
        assertEquals("No, not now", Form.fits(visa, " no not now "));
        assertThrows(IllegalArgumentException.class, () -> Form.fits(visa, "No"));
        assertThrows(IllegalArgumentException.class, () -> Form.fits(q("q", "Notice", "text"), "  "));
    }

    @Test void remembersAnswersAndWhatWasSent() throws Exception {
        try (var store = new Store(dir.resolve("a.db"))) {
            store.saveAnswer("What is your notice period?", "60 days");
            store.saveAnswer("Notice period (days)", "30 days");
            assertEquals(1, store.answers().size());
            assertEquals("30 days", store.answer("Your notice period").get("a"));
            var rules = new ObjectMapper().readValue("{\"maxYears\":9,\"myYears\":4,\"titleAllow\":[\"engineer\"],\"titleBlock\":[],\"locations\":[\"india\"],\"keywords\":{},\"dailySearch\":true,\"dailyTime\":\"09:00\"}", Settings.class);
            store.addBoard("greenhouse", "acme", 1);
            store.saveBoard("greenhouse", "acme", List.of(new Job("greenhouse", "acme", "1", "Acme", "Engineer", "India", "https://x.y/1", "Kafka. Pay 22 - 30 LPA", "2026-12-01")), rules);
            long id = ((Number) store.jobs("matches", "").getFirst().get("id")).longValue();
            assertEquals("22 to 30 LPA", store.job(id).get("pay"));
            store.keep(id);
            assertEquals(1, store.toApply().size());
            store.draft(id);
            assertEquals("draft", store.job(id).get("status"));
            store.sent(id, Map.of("Notice", "30 days"));
            assertEquals("applied", store.job(id).get("status"));
            assertEquals(1, store.sentToday());
            assertTrue(store.toApply().isEmpty());
            assertNotNull(store.appliedBefore("ACME", "engineer"));
            store.draft(id);
            assertEquals("applied", store.job(id).get("status"), "a sent application never goes back to a draft");
        }
    }

    @Test void warnsAboutSuspiciousListings() {
        assertNotNull(Matcher.warning("Pay a joining fee of 500"));
        assertNotNull(Matcher.warning("Send your CV to hr.hiring@gmail.com"));
        assertNull(Matcher.warning("We never ask for money. You will build our security training platform."));
    }

    @Test void putsWantedCompaniesFirst() throws Exception {
        var s = new ObjectMapper().readValue("{\"maxYears\":9,\"titleAllow\":[\"x\"],\"titleBlock\":[],\"locations\":[\"x\"],\"keywords\":{},\"dailySearch\":true,\"dailyTime\":\"09:00\",\"wanted\":[\"razorpay\"],\"types\":[\"Product-based\"],\"fields\":[\"Fintech\"]}", Settings.class);
        assertEquals(106, Companies.boost("razorpaysoftwareprivatelimited", s));
        assertEquals(3, Companies.boost("GitLab", s));
        assertEquals(0, Companies.boost("Never heard of it", s));
    }
}
