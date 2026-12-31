package app.jobhunt.profile;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Made-up people. When a real resume is read wrongly, copy its layout here with invented details. */
class ResumeTest {
    private static final YearMonth NOW = YearMonth.of(2026, 12);
    private static Resume.Parsed read(String text, String... links) { return Resume.read(new Resume.Source(text, List.of(links)), NOW); }

    private static final String MEERA = """
            MEERA IYER
            Noida, India • +91 98765 43210 • meera@example.com
            SUMMARY
            Backend engineer with 5+ years.
            TECHNICAL SKILLS
            Languages: Java (17/21), SQL, Spring Boot, Go
            EXPERIENCE
            Acme Noida, India
            Software Engineer II Feb 2025 – Present
            • Built Kafka services and a React page that runs from Jan 2020 to Mar 2020 data
            across many teams
            Globex Bank (via Initech) Bengaluru, India
            Software Engineer Aug 2022 – Jan 2025
            • Tuned PostgreSQL.
            Globex Bank Pune
            Software Engineering Intern Jan 2022 – Jul 2022
            EDUCATION
            B.Tech in Computer Science, Example University — CGPA 8.4 / 10.0 2017 – 2021
            """;

    @Test void readsATypicalResume() {
        var r = read(MEERA, "mailto:meera@example.com", "https://www.linkedin.com/in/meera/", "https://github.com/meera/ledger", "https://meera.dev/");
        var p = r.profile();
        assertEquals("Meera Iyer", p.name()); assertEquals("meera@example.com", p.email()); assertEquals("+91 98765 43210", p.phone()); assertEquals("Noida", p.city());
        assertEquals("https://www.linkedin.com/in/meera", p.linkedin()); assertEquals("https://github.com/meera", p.github()); assertEquals("https://meera.dev", p.portfolio());
        assertEquals(3, p.work().size());
        assertEquals(new Profile.Work("Acme", "Software Engineer II", "2025-02", ""), bare(p.work().get(0)));
        assertEquals(new Profile.Work("Globex Bank (via Initech)", "Software Engineer", "2022-08", "2025-01"), bare(p.work().get(1)));
        assertEquals(List.of(new Profile.Study("Example University", "B.Tech in Computer Science", "2017 – 2021", "8.4 / 10.0")), p.education());
        assertEquals(4.4, r.years(), "the internship is not counted"); assertEquals("Backend", r.role());
        assertEquals(List.of("Java", "SQL", "Spring Boot"), p.skills().subList(0, 3)); assertTrue(p.skills().containsAll(List.of("Go", "Kafka", "PostgreSQL")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Senior Developer, Acme  Jan 2022 – Present", "Acme | Senior Developer | 01/2022 - Present", "Acme\nSenior Developer\nJan 2022 - Current", "Senior Developer (Jan '22 – till date)\nAcme", "Senior Developer at Acme, Pune  Jan 2022 to Present"})
    void understandsDifferentLayouts(String job) {
        assertEquals(List.of(new Profile.Work("Acme", "Senior Developer", "2022-01", "")), read("Ravi Kumar\nWork Experience:\n" + job + "\n- Did things.\nand more of it.\n- Led a team.").profile().work().stream().map(ResumeTest::bare).toList());
    }

    @Test void overlappingJobsCountOnce() {
        assertEquals(2.0, Resume.years(List.of(new Profile.Work("A", "Developer", "2024-01", "2025-12"), new Profile.Work("B", "Consultant", "2024-06", "2024-12")), "", NOW));
    }
    @Test void inventsNothing() {
        var r = read("Some notes about gardening, roses and the weather in spring.");
        assertEquals("", r.profile().name()); assertTrue(r.profile().work().isEmpty()); assertEquals(0, r.years()); assertEquals("", r.profile().linkedin());
    }
    @Test void projectAndPracticeSitesAreNotAPortfolio() {
        assertEquals("", read("Asha Rao\nleetcode.com/asha | asha@example.com\nSkills\nNode.js, Next.js", "https://leetcode.com/asha").profile().portfolio());
    }
    @Test void readsWordFiles() throws Exception {
        String w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(("<w:document " + w + "><w:p><w:r><w:t>Asha Rao</w:t></w:r></w:p><w:p><w:r><w:t>Experience</w:t></w:r></w:p><w:p><w:r><w:t>Developer, Acme</w:t><w:tab/><w:t>Jan 2022 - Present</w:t></w:r></w:p>"
                    + "<w:p><w:pPr><w:pStyle w:val=\"ListBullet\"/></w:pPr><w:r><w:t>Moved data from Jan 2020 to Mar 2020 into a new system for reporting</w:t></w:r></w:p></w:document>").getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(List.of(new Profile.Work("Acme", "Developer", "2022-01", "")), Resume.read(Resume.open(out.toByteArray()), NOW).profile().work().stream().map(ResumeTest::bare).toList());
    }
    @Test void refusesOtherFiles() {
        for (String s : new String[] {"just text", "%PDF-1.4 broken", "PK not really a zip"}) assertThrows(IllegalArgumentException.class, () -> Resume.open(s.getBytes(StandardCharsets.UTF_8)));
    }
    @Test void checksLinks() {
        assertEquals("https://linkedin.com/in/asha", profile("linkedin.com/in/asha", "").checked().linkedin());
        assertThrows(IllegalArgumentException.class, () -> profile("asha", "").checked());
        assertThrows(IllegalArgumentException.class, () -> profile("https://evil.com/linkedin.com/in/x", "").checked());
        assertThrows(IllegalArgumentException.class, () -> profile("", "javascript:alert(1)").checked());
    }
    private static Profile profile(String linkedin, String site) { return new Profile("Asha", "", "", "", linkedin, "", site, null, null, null, null, ""); }

    /** The same job without its description, for tests that are about dates and names. */
    private static Profile.Work bare(Profile.Work w) { return new Profile.Work(w.company(), w.title(), w.from(), w.to()); }

    @Test void readsWhatWasDoneInEachJob() {
        var work = read("Ravi Kumar\nWork Experience:\nSenior Developer | Acme | Jan 2022 - Present\n• Built the payment service in Java\nand Kafka.\n• Led two people.\nDeveloper | Globex | Jan 2020 - Dec 2021\n• Wrote APIs.\nEducation\nB.Tech, IIT, 2019").profile().work();
        assertEquals("Built the payment service in Java and Kafka.\nLed two people.", work.get(0).about());
        assertEquals("Wrote APIs.", work.get(1).about());
    }

    private static final String TOP = "Asha Rao\nPune | asha@example.com | +91 98765 43210\n";

    @Test void keepsEverySkillThatIsWritten() {
        var skills = read(TOP + "SKILLS\nLanguages: Java (8/17), SQL, Hibernate/JPA\nMessaging: Apache Kafka, CDC\n(Debezium), Idempotency, Data\nModeling, Rate Limiting\nCloud: CI/CD (GitHub Actions), PagerDuty\nEXPERIENCE\nEngineer | Acme | Jan 2022 - Present\n• Made a Jira-style tracker with Redis.").profile().skills();
        assertEquals(List.of("Java", "SQL", "Hibernate", "JPA", "Kafka", "CDC", "Debezium", "Idempotency", "Data Modeling", "Rate Limiting", "CI/CD", "GitHub Actions", "PagerDuty", "Redis"), skills);
    }

    @Test void readsSkillsWithoutLabels() {
        assertEquals(List.of("Java", "Python", "Docker", "Event Sourcing"), read(TOP + "Skills\nJava, Python\nDocker, Event Sourcing\nExperience\nEngineer, Acme, Jan 2022 - Present, doing many useful things for the team every day").profile().skills());
        assertEquals(List.of("Team Work", "Docker", "Problem Solving"), read(TOP + "Skills\n• Team Work\n• Docker\n• Problem Solving\nExperience\nEngineer, Acme, Jan 2022 - Present, doing many useful things for the team every day").profile().skills());
    }

    @Test void readsProjects() {
        var p = read(TOP + "PROJECTS\nLedger Service [GitHub] Java 21, PostgreSQL 16, Docker\n• Kept a ledger of every single transfer between two wallets, and refused a transfer when the balance was\nToo low.\n• Tested it.\nChat App | React, Node.js | Jan 2023 - Mar 2023\n• Sent messages.\nPortfolio Site\nHTML, CSS\n• Showed my work.\nEDUCATION\nB.Tech, IIT Delhi, 2019").profile().projects();
        assertEquals(List.of("Ledger Service", "Chat App", "Portfolio Site"), p.stream().map(Profile.Project::name).toList());
        assertEquals(List.of("Java 21, PostgreSQL 16, Docker", "React, Node.js", "HTML, CSS"), p.stream().map(Profile.Project::tech).toList());
        assertTrue(p.get(0).about().endsWith("was Too low.\nTested it."), p.get(0).about());
    }

    @Test void projectLinksAreMatchedOnlyWhenCertain() {
        String text = TOP + "PROJECTS\nWallet [GitHub]\n• Kept a ledger of transfers.\nTracker [GitHub]\n• Found issues quickly.";
        var both = List.of("https://github.com/asha", "https://github.com/asha/wallet", "https://github.com/asha/tracker");
        assertEquals(List.of("https://github.com/asha/wallet", "https://github.com/asha/tracker"), Resume.read(new Resume.Source(text, both), NOW).profile().projects().stream().map(Profile.Project::link).toList());
        assertEquals(List.of("", ""), Resume.read(new Resume.Source(text, both.subList(0, 2)), NOW).profile().projects().stream().map(Profile.Project::link).toList());
    }

    @Test void readsMarks() {
        assertEquals(List.of("8.35 / 10.0"), grades("B.Tech in CS, Example University — CGPA 8.35 / 10.0 2017 – 2021"));
        assertEquals(List.of("8.4", "91.2%"), grades("B.E, Pune University, 2020\nCGPA: 8.4\nClass XII, City School, 2016\n91.2%"));
        assertEquals(List.of(""), grades("B.Tech, IIT Delhi, 2015 - 2019"));
    }
    private static List<String> grades(String education) { return read(TOP + "EDUCATION\n" + education + "\nINTERESTS\nReading long books about trains and maps of old cities").profile().education().stream().map(Profile.Study::grade).toList(); }
}
