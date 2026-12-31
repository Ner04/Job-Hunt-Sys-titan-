package app.jobhunt.applying.forms;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.Settings;
import app.jobhunt.profile.Profile;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuestionTest {
    @TempDir Path dir;

    private static final Profile ME = new Profile("Asha Devi Rao", "a@x.com", "+91 98765 43210", "Noida", "https://linkedin.com/in/asha", "https://github.com/asha", "", List.of("Java"),
            List.of(new Profile.Work("Northwind", "Engineer", "2023-08", "")), List.of(), List.of(), "asha.pdf");

    private static Question q(String name, String label, String kind, String... options) { return new Question(name, label, true, kind, List.of(options)); }

    private Settings settings() throws Exception { try (var s = new Stores(dir.resolve("t.db"))) { return s.settings.load(); } }

    @Test void fillsInOnlyWhatTheProfileSaysForCertain() {
        assertEquals("Asha", Question.fromProfile(q("first_name", "First Name", "text"), ME));
        assertEquals("Rao", Question.fromProfile(q("last_name", "Last Name", "text"), ME));
        assertEquals("https://linkedin.com/in/asha", Question.fromProfile(q("question_9", "LinkedIn Profile", "text"), ME));
        assertEquals("Northwind", Question.fromProfile(q("question_9", "Current Company", "text"), ME));
        assertNull(Question.fromProfile(q("question_9", "Website", "text"), ME), "nothing to say, so the person is asked");
        assertNull(Question.fromProfile(q("question_9", "Which city would you like to work in?", "text"), ME));
        assertNull(Question.fromProfile(q("question_9", "Have you ever worked at the company in your LinkedIn profile?", "text"), ME));
    }

    @Test void asksAgainWhenAnOldAnswerMayNotFit() throws Exception {
        var s = settings();
        assertTrue(Question.askAgain(q("q", "Have you worked with us before?", "one"), s));
        assertTrue(Question.askAgain(q("q", "Why do you want to change jobs?", "long"), s));
        assertTrue(Question.askAgain(q("q", "Expected CTC", "text"), s));
        assertTrue(Question.askAgain(q("q", "What are your pronouns?", "text"), s));
        assertFalse(Question.askAgain(q("q", "What is your notice period?", "text"), s));
    }

    @Test void sameQuestionInOtherWords() {
        assertEquals(Question.key("What is your notice period?"), Question.key("Notice Period (in days)*"));
        assertEquals(Question.key("Expected CTC in LPA"), Question.key("What are your salary expectations?"));
        assertEquals("current salary", Question.key("What is your current annual CTC?"));
        assertNotEquals(Question.key("Are you allowed to work in India?"), Question.key("Are you allowed to work in the UK?"));
        assertFalse(Question.key("Is the salary range for this role fine with you?").endsWith(" salary"));
    }

    @Test void choosesOnlyFromWhatIsOffered() {
        var visa = q("q", "Visa?", "one", "Yes", "No, not now");
        assertEquals("No, not now", Question.fits(visa, " no not now "));
        assertThrows(IllegalArgumentException.class, () -> Question.fits(visa, "No"));
        assertThrows(IllegalArgumentException.class, () -> Question.fits(q("q", "Notice", "text"), "  "));
    }

    @Test void draftsOnlyQuestionsThatNeedWriting() {
        for (String l : List.of("Why do you want to join us?", "Describe a project you are proud of", "What makes you a good fit?")) assertTrue(Question.open(new Question("q", l, true, "text", List.of())), l);
        assertTrue(Question.open(new Question("q", "Cover letter", true, "long", List.of())));
        for (String l : List.of("Notice period", "Years of Java", "Current city")) assertFalse(Question.open(new Question("q", l, true, "text", List.of())), l);
        for (String l : List.of("Explain your expected salary", "Describe your gender identity", "Why is your notice period long?")) assertFalse(Question.open(new Question("q", l, true, "long", List.of())), l);
        assertFalse(Question.open(new Question("q", "Why us?", true, "one", List.of("A", "B"))));
    }

    @Test void asksForConsentEveryTime() {
        for (String l : List.of("I acknowledge the privacy policy", "Do you agree to our terms?", "I consent to being contacted")) assertTrue(Question.consent(new Question("q", l, true, "one", List.of("Yes"))), l);
        assertFalse(Question.consent(new Question("q", "Do you require visa sponsorship?", true, "one", List.of("Yes", "No"))));
    }
}
