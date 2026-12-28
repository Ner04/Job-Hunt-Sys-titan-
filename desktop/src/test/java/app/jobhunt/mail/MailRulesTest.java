package app.jobhunt.mail;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Add a case here whenever a real email is read wrongly. Change names and links first. */
class MailRulesTest {
    private static final LocalDateTime SENT = LocalDateTime.of(2026, 12, 24, 9, 0);

    private static MailRules.Found read(String from, String subject, String body, boolean reply, boolean bulk) {
        return MailRules.read(new MailRules.Mail("", from, subject, body, reply, bulk, SENT));
    }
    private static String kind(String subject, String body) {
        var f = read("jobs@acme.com", subject, body, false, false);
        return f == null ? "none" : f.kind();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            applied    | Thank you for applying to Acme!       | We've received your application for the Engineer role. If you match, we will invite you to an interview.
            applied    | Your application                      | Thank you for your application for this position. Should you be selected, we will schedule a call.
            rejected   | Your application                      | Thank you for applying for the role. Unfortunately, we have decided not to proceed forward with your application.
            rejected   | Update on your application            | We will be moving forward with other candidates for this position.
            rejected   | Your application                      | We regret to inform you that the position has been filled.
            assessment | Next steps for the Engineer role      | Please complete the online assessment using the link below.
            assessment | HackerRank test invitation            | You have been invited for the developer role.
            interview  | Engineer role                         | We would like to schedule a technical interview with you.
            interview  | Engineer role                         | Congratulations, you have been shortlisted.
            offer      | Your offer for the Engineer position  | We are pleased to offer you the position.
            unfinished | Reminder: role at Acme                | Please complete your application. The link expires in 48 hours.
            none       | We received your application           | Your credit card application was received.
            none       | Dinner on Friday                      | Shall we meet at eight?
            """)
    void tellsWhatAnEmailIs(String expected, String subject, String body) { assertEquals(expected, kind(subject, body)); }

    @Test void quotedTextIsNotAnInvite() {
        assertEquals("reply", read("asha@acme.com", "Re: Backend role", "Thanks, noted.\n\nOn Wed, Dec 23, 2026 at 10:50 PM me <me@x.com>\nwrote:\n> can we schedule an interview for the role?", true, false).kind());
    }
    @Test void newslettersAreKeptApart() { assertEquals("check", read("hi@coach.io", "Master your job interview", "Schedule a free call with our career team", false, true).kind()); }
    @Test void linkedInConfirmationGivesCompanyAndTitle() {
        var f = read("jobs-noreply@linkedin.com", "Asha, your application was sent to Acme", "Your application was sent to Acme\n\nSoftware Engineer 2\nAcme · Pune", false, false);
        assertEquals("applied", f.kind()); assertEquals("Acme", f.who()); assertEquals("Software Engineer 2", f.title());
    }
    @Test void linkedInMessagesAreCounted() { assertEquals(3, read("messaging-digest-noreply@linkedin.com", "Arun just messaged you", "3 new messages await your response", false, false).count()); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Complete the test by December 25, 2026:                        | 2026-12-25T23:59
            Please finish it before 27th Dec.                              | 2026-12-27T23:59
            The deadline is 28/12/2026 at 6:30 PM.                         | 2026-12-28T18:30
            Submit by January 3.                                           | 2027-01-03T23:59
            The link expires in 48 hours.                                  | 2026-12-26T09:00
            Complete the assessment within 3 days.                         | 2026-12-27T09:00
            Take the test by 30 Dec. The link is valid for 24 hours.       | 2026-12-25T09:00
            """)
    void findsDeadlines(String text, LocalDateTime expected) { assertEquals(expected, MailRules.deadline(text, SENT)); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Our team will respond within 5 days.
            We were founded by two engineers on 3 March 2015.
            Complete the test by 31 Feb 2027.
            """)
    void ignoresDatesThatAreNotDeadlines(String text) { assertNull(MailRules.deadline(text, SENT)); }

    @Test void skipsOwnAndIgnoredSenders() {
        assertFalse(MailRules.worthReading("me@gmail.com", "Application", false, "me@gmail.com", List.of()));
        assertFalse(MailRules.worthReading("x@news.spam.com", "Interview", false, "me@gmail.com", List.of("spam.com")));
    }
}
