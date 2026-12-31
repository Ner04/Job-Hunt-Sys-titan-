package app.jobhunt.jobs;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.common.TestRules;
import app.jobhunt.jobs.Boards;
import app.jobhunt.jobs.Job;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MatcherTest {
    private static Job job(String id, String title, String place, String text) { return new Job("greenhouse", "acme", id, "Acme", title, place, "https://x", text, "2026-12-01"); }

    @Test void filtersJobsAndSaysWhy() {
        var none = Set.<String>of();
        assertEquals("new", Matcher.judge(job("1", "Java Engineer", "Pune", "3+ years of experience in Java"), TestRules.RULES, none).status());
        assertEquals("Asks for 7+ years", Matcher.judge(job("1", "Java Engineer", "Pune", "7–12 years of experience"), TestRules.RULES, none).reason());
        assertEquals("Outside your locations", Matcher.judge(job("1", "Java Engineer", "Indianapolis", ""), TestRules.RULES, none).reason());
        assertEquals("new", Matcher.judge(job("1", "Internal Tools Engineer", "Pune", ""), TestRules.RULES, none).status());
        assertEquals(0, Matcher.judge(job("1", "Engineer", "Pune", "JavaScript"), TestRules.RULES, none).score());
        assertNull(Matcher.minYears("We are 25 years old. Our team has 12 years of combined experience."));
    }

    @Test void judgesTheChances() {
        assertEquals("good", Matcher.fit("Engineer", 3, 4)); assertEquals("stretch", Matcher.fit("Engineer", 5, 4));
        assertEquals("long", Matcher.fit("Engineer", 7, 4)); assertEquals("stretch", Matcher.fit("Lead Engineer", 3, 4)); assertEquals("unknown", Matcher.fit("Engineer", null, 4));
    }

    @Test void boardTextIsPlain() { assertEquals("Java & SQL\n• 4+ years", Boards.text("&lt;p&gt;Java &amp;amp; SQL&lt;/p&gt;&lt;ul&gt;&lt;li&gt;4+ years&lt;/li&gt;&lt;/ul&gt;")); }

    @Test void scoresHowWellAJobMatches() {
        assertEquals(100, Matcher.percent(5, 5, 3, 4.3));
        assertEquals(50, Matcher.percent(1, 3, 2, 4.3));
        assertEquals(75, Matcher.percent(4, 4, 8, 4.3));
        assertNull(Matcher.percent(1, 2, null, 4.3), "too little to go on");
    }
}
