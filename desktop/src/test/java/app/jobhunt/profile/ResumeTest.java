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
            Software Engineer II Jun 2025 – Present
            • Built Kafka services and a React page that runs from Jan 2020 to Mar 2020 data
            across many teams
            Globex Bank (via Initech) Bengaluru, India
            Software Engineer Aug 2022 – May 2025
            • Tuned PostgreSQL.
            Globex Bank Pune
            Software Engineering Intern Jan 2022 – Jul 2022
            EDUCATION
            B.Tech in Computer Science, Centurion University — CGPA 9.1 / 10.0 2018 – 2022
            """;

    @Test void readsATypicalResume() {
        var r = read(MEERA, "mailto:meera@example.com", "https://www.linkedin.com/in/meera/", "https://github.com/meera/ledger", "https://meera.dev/");
        var p = r.profile();
        assertEquals("Meera Iyer", p.name()); assertEquals("meera@example.com", p.email()); assertEquals("+91 98765 43210", p.phone()); assertEquals("Noida", p.city());
        assertEquals("https://www.linkedin.com/in/meera", p.linkedin()); assertEquals("https://github.com/meera", p.github()); assertEquals("https://meera.dev", p.portfolio());
        assertEquals(3, p.work().size());
        assertEquals(new Profile.Work("Acme", "Software Engineer II", "2025-06", ""), bare(p.work().get(0)));
        assertEquals(new Profile.Work("Globex Bank (via Initech)", "Software Engineer", "2022-08", "2025-05"), bare(p.work().get(1)));
        assertEquals(List.of(new Profile.Study("Centurion University", "B.Tech in Computer Science", "2018 – 2022")), p.education());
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
    private static Profile profile(String linkedin, String site) { return new Profile("Asha", "", "", "", linkedin, "", site, null, null, null, ""); }

    /** The same job without its description, for tests that are about dates and names. */
    private static Profile.Work bare(Profile.Work w) { return new Profile.Work(w.company(), w.title(), w.from(), w.to()); }

    @Test void readsWhatWasDoneInEachJob() {
        var work = read("Ravi Kumar\nWork Experience:\nSenior Developer | Acme | Jan 2022 - Present\n• Built the payment service in Java\nand Kafka.\n• Led two people.\nDeveloper | Globex | Jan 2020 - Dec 2021\n• Wrote APIs.\nEducation\nB.Tech, IIT, 2019").profile().work();
        assertEquals("Built the payment service in Java and Kafka.\nLed two people.", work.get(0).about());
        assertEquals("Wrote APIs.", work.get(1).about());
    }
}
