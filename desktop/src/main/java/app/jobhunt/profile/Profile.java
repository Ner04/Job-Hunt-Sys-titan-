package app.jobhunt.profile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** What the person says about themselves. The resume suggests it; the person checks and saves it. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Profile(String name, String email, String phone, String city, String linkedin, String github, String portfolio,
               List<String> skills, List<Work> work, List<Project> projects, List<Study> education, String resume) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Work(String company, String title, String from, String to, boolean now, String about) {
        public Work(String company, String title, String from, String to) { this(company, title, from, to, !from.isEmpty() && to.isEmpty(), ""); }
        /** Profiles saved before the "I currently work here" box marked it by leaving the end empty. */
        public boolean here() { return now || (from != null && !from.isBlank() && (to == null || to.isBlank())); }
    }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Study(String school, String degree, String years, String grade) {
        public Study(String school, String degree, String years) { this(school, degree, years, ""); }
    }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Project(String name, String tech, String link, String about) {}

    public Profile {
        name = tidy(name, 120); email = tidy(email, 254); phone = tidy(phone, 30); city = tidy(city, 80); resume = tidy(resume, 200);
        linkedin = tidy(linkedin, 300); github = tidy(github, 300); portfolio = tidy(portfolio, 300);
        skills = skills == null ? List.of() : skills.stream().map(s -> tidy(s, 60)).filter(s -> !s.isEmpty()).distinct().limit(100).toList();
        work = work == null ? List.of() : work.stream().map(w -> new Work(tidy(w.company, 160), tidy(w.title, 160), tidy(w.from, 7), w.now ? "" : tidy(w.to, 7), w.here(), lines(w.about))).filter(w -> !(w.company + w.title).isEmpty()).limit(30).toList();
        projects = projects == null ? List.of() : projects.stream().map(p -> new Project(tidy(p.name, 200), tidy(p.tech, 300), tidy(p.link, 300), lines(p.about))).filter(p -> !(p.name + p.about).isEmpty()).limit(20).toList();
        education = education == null ? List.of() : education.stream().map(e -> new Study(tidy(e.school, 200), tidy(e.degree, 200), tidy(e.years, 30), tidy(e.grade, 40))).filter(e -> !(e.school + e.degree).isEmpty()).limit(15).toList();
    }

    /** Keeps the line breaks, since each line of a job description is one point. */
    private static String lines(String s) {
        s = s == null ? "" : s.replace("\r", "").replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").strip();
        return s.length() > 5000 ? s.substring(0, 5000) : s;
    }

    private static String tidy(String s, int max) {
        s = s == null ? "" : s.replaceAll("\\s+", " ").strip();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Throws IllegalArgumentException with a message fit for the screen; returns the profile with complete links. */
    public Profile checked() {
        for (Work w : work) for (String m : new String[] {w.from, w.to})
            if (!m.isEmpty() && !m.matches("(19|20)\\d\\d-(0[1-9]|1[0-2])")) throw new IllegalArgumentException("Choose a month and year for " + (w.company.isEmpty() ? w.title : w.company) + ".");
        return new Profile(name, email, phone, city, link(linkedin, "LinkedIn", "linkedin.com"), link(github, "GitHub", "github.com"), link(portfolio, "portfolio", null), skills, work, projects.stream().map(p -> new Project(p.name, p.tech, link(p.link, "project", null), p.about)).toList(), education, resume);
    }

    private static String link(String s, String what, String host) {
        if (s.isEmpty()) return s;
        String url = s.matches("(?i)https?://.*") ? s : "https://" + s;
        if (!url.matches("(?i)https?://([\\w-]+\\.)+[a-z]{2,}([/?#]\\S*)?") || (host != null && !url.matches("(?i)https?://([\\w-]+\\.)*" + host.replace(".", "\\.") + "/.+")))
            throw new IllegalArgumentException("That " + what + " link does not look right. Copy it from your browser's address bar.");
        return url;
    }
}
