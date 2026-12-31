package app.jobhunt.profile;

import app.jobhunt.jobs.Matcher;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;

/** Reads a resume on this computer, with rules and no AI. It only reports what is written there; the person checks the result. */
public final class Resume {
    /** The text, and the addresses behind any links, which are often not spelled out. */
    public record Source(String text, List<String> links) {}
    record Parsed(Profile profile, double years, String role, List<String> topSkills) {}

    private static final int MAX_PART = 8_000_000;

    // ---------- Reading the file ----------

    public static Source open(byte[] file) throws IOException {
        Source s;
        if (file.length > 4 && new String(file, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("%PDF")) s = pdf(file);
        else if (file.length > 4 && file[0] == 'P' && file[1] == 'K') s = docx(file);
        else throw new IllegalArgumentException("Upload your resume as a PDF or a Word file (.docx).");
        if (s.text.replaceAll("\\W", "").length() < 80) throw new IllegalArgumentException("There is no readable text in that file. It may be a scan or a picture. Export it again from Word or Google Docs.");
        return s;
    }

    private static Source pdf(byte[] file) throws IOException {
        try (var doc = PDDocument.load(file)) {
            if (doc.getNumberOfPages() > 15) throw new IllegalArgumentException("That file has more than 15 pages. Upload only your resume.");
            var links = new ArrayList<String>();
            for (var page : doc.getPages()) for (var a : page.getAnnotations()) if (a instanceof PDAnnotationLink l && l.getAction() instanceof PDActionURI u && u.getURI() != null) links.add(u.getURI());
            return new Source(new PDFTextStripper().getText(doc), links);
        } catch (InvalidPasswordException | NoClassDefFoundError e) { throw new IllegalArgumentException("That PDF is locked with a password. Save a copy without one and try again."); }
        catch (IOException | RuntimeException | StackOverflowError e) {
            if (e instanceof IllegalArgumentException) throw e;
            throw new IllegalArgumentException("That PDF could not be read. Export it again and try once more.");
        }
    }

    private static Source docx(byte[] file) throws IOException {
        var parts = new TreeMap<String, byte[]>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry())
                if (e.getName().matches("word/(document|header\\d*)\\.xml|word/_rels/(document|header\\d*)\\.xml\\.rels")) parts.put(e.getName(), limited(zip));
        }
        if (!parts.containsKey("word/document.xml")) throw new IllegalArgumentException("Upload your resume as a PDF or a Word file (.docx).");
        var text = new StringBuilder();
        var links = new ArrayList<String>();
        try {
            // Contact details are often in the page header, so that comes first.
            for (var p : parts.entrySet()) if (p.getKey().startsWith("word/header")) words(p.getValue(), text);
            words(parts.get("word/document.xml"), text);
            for (var p : parts.entrySet()) if (p.getKey().endsWith(".rels")) {
                var x = xml(p.getValue());
                while (x.hasNext()) if (x.next() == XMLStreamConstants.START_ELEMENT && String.valueOf(x.getAttributeValue(null, "Type")).endsWith("/hyperlink")) links.add(x.getAttributeValue(null, "Target"));
            }
        } catch (XMLStreamException e) { throw new IllegalArgumentException("That Word file could not be read. Save it again and try once more."); }
        return new Source(text.toString(), links);
    }

    private static byte[] limited(InputStream in) throws IOException {
        byte[] b = in.readNBytes(MAX_PART + 1);
        if (b.length > MAX_PART) throw new IllegalArgumentException("That file is too large to be a resume.");
        return b;
    }

    private static javax.xml.stream.XMLStreamReader xml(byte[] b) throws XMLStreamException {
        var f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return f.createXMLStreamReader(new ByteArrayInputStream(b));
    }

    private static void words(byte[] b, StringBuilder out) throws XMLStreamException {
        var x = xml(b);
        boolean inText = false;
        while (x.hasNext()) switch (x.next()) {
            case XMLStreamConstants.START_ELEMENT -> { switch (x.getLocalName()) { case "t" -> inText = true; case "tab" -> out.append("  "); case "br" -> out.append('\n'); case "numPr" -> { if (!out.toString().endsWith("• ")) out.append("• "); } case "pStyle" -> { if (String.valueOf(x.getAttributeValue(x.getNamespaceURI(), "val")).matches("(?i)list.*|.*bullet.*")) out.append("• "); } default -> { } } }
            case XMLStreamConstants.END_ELEMENT -> { if (x.getLocalName().equals("t")) inText = false; else if (x.getLocalName().equals("p")) out.append('\n'); }
            case XMLStreamConstants.CHARACTERS -> { if (inText) out.append(x.getText()); }
            default -> { }
        }
    }

    // ---------- Understanding it ----------

    private static final Map<String, String> SECTIONS = new LinkedHashMap<>();
    static {
        SECTIONS.put("summary", "(professional |career |executive )?(summary|profile|objective)|about( me)?");
        SECTIONS.put("skills", "(technical |key |core |professional )?(skills|competencies)( (&|and) (tools|technologies|expertise))?|technologies|tech stack|skill set");
        SECTIONS.put("work", "(professional |work |relevant |industry )?experience|employment( history)?|work history|internships?|experience (&|and) internships?");
        SECTIONS.put("projects", "((personal|academic|key|side|selected) )?projects|open source( contributions)?");
        SECTIONS.put("education", "education(al)?( (background|qualifications?|details))?|academics?|academic (background|qualifications?|details)");
        SECTIONS.put("other", "certifications?.*|achievements?.*|awards?.*|honou?rs.*|publications?|languages|interests|hobbies|extra.?curricular.*|activities|volunteer.*|references|declaration|personal details|courses?|leadership.*|positions? of responsibility|coding profiles?");
    }
    private static final String MON = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?", POINT = "(?:" + MON + "[ ,'’]*(?:20|19)?\\d{2}|(?:0?[1-9]|1[0-2])[/.](?:20|19)\\d{2}|(?:20|19)\\d{2})";
    private static final Pattern RANGE = Pattern.compile("\\(?\\b(" + POINT + ")\\s*(?:-|–|—|−|\\bto\\b|\\btill\\b)\\s*(" + POINT + "|present|current|now|till date|to date|ongoing|today)\\b\\)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE = Pattern.compile("\\b(engineer|developer|programmer|sde|swe|sdet|analyst|manager|intern|internship|trainee|lead|architect|consultant|designer|scientist|tester|administrator|associate|specialist|founder|co-founder|freelancer?|researcher|officer|head|director|apprentice)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEGREE = Pattern.compile("\\b(b\\.? ?tech|m\\.? ?tech|b\\.?e\\b|m\\.?e\\b|b\\.? ?sc|m\\.? ?sc|bca|mca|mba|bba|b\\.? ?com|m\\.? ?com|ph\\.? ?d|bachelor|master|diploma|b\\.?s\\b|m\\.?s\\b|class (x|xii|10|12)|higher secondary|senior secondary|intermediate|matriculation)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCHOOL = Pattern.compile("\\b(university|college|institute|school|academy|iit|nit|iiit|bits|vit|polytechnic|vidyalaya)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BULLET = Pattern.compile("^\\s*[•●▪◦‣∙·*➢➤»\\uf0b7\\uf0a7o–-]\\s+");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), PHONE = Pattern.compile("(?<![\\d/])(?:\\+\\d{1,3}[ -]?)?(?:\\(?\\d{2,5}\\)?[ -]?){2,4}\\d{2,5}(?!\\d)");
    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/[^\\s|,;)•]*)?");
    private static final List<String> CITIES = List.of("Bengaluru", "Bangalore", "Hyderabad", "Pune", "Noida", "Greater Noida", "Gurugram", "Gurgaon", "New Delhi", "Delhi", "Ghaziabad", "Faridabad", "Mumbai", "Navi Mumbai", "Thane", "Chennai", "Kolkata", "Ahmedabad", "Jaipur", "Indore",
            "Bhubaneswar", "Kochi", "Coimbatore", "Chandigarh", "Mohali", "Lucknow", "Kanpur", "Nagpur", "Bhopal", "Patna", "Trivandrum", "Thiruvananthapuram", "Visakhapatnam", "Mysuru", "Mysore", "Vadodara", "Surat", "Dehradun", "Ranchi", "Guwahati", "London", "Dubai", "Singapore", "Berlin", "Toronto", "New York", "San Francisco", "Remote");
    private static final Pattern PLACE = Pattern.compile("[\\s,|·(–-]*\\b(" + CITIES.stream().sorted((a, b) -> b.length() - a.length()).map(Pattern::quote).collect(Collectors.joining("|")) + ")\\b[)]?(\\s*,\\s*[A-Za-z .]{2,20})?\\s*[)]?\\s*$", Pattern.CASE_INSENSITIVE);
    /** Words that are never a personal site. */
    private static final Pattern NOT_PORTFOLIO = Pattern.compile("(?i)(linkedin|github|gitlab|leetcode|hackerrank|hackerearth|codeforces|codechef|geeksforgeeks|stackoverflow|google|gmail|youtube|credly|coursera|udemy|kaggle|twitter|x|facebook|instagram|bitbucket|npmjs|apple)\\.(com|org|net)$");

    /** Skill, the role it points to, and other spellings. */
    private static final String[][] SKILLS = {
        {"Java", "Backend"}, {"Spring Boot", "Backend", "springboot"}, {"Spring", "Backend"}, {"Spring Security", "Backend"}, {"Hibernate", "Backend"}, {"JPA", "Backend"}, {"Microservices", "Backend", "microservice"}, {"REST APIs", "Backend", "rest api", "restful"}, {"GraphQL", ""}, {"gRPC", "Backend"},
        {"Kafka", "Backend"}, {"RabbitMQ", "Backend"}, {"Debezium", "Backend"}, {"CDC", "Backend"}, {"Node.js", "Backend", "nodejs", "node js"}, {"Express", "Backend", "express.js", "expressjs"}, {"NestJS", "Backend"}, {"Django", "Backend"}, {"Flask", "Backend"}, {"FastAPI", "Backend"}, {"Go", "Backend", "golang"}, {"Rust", "Backend"}, {"C++", ""}, {"C#", "Backend"}, {".NET", "Backend", "asp.net"}, {"PHP", "Backend"}, {"Laravel", "Backend"}, {"Ruby on Rails", "Backend"}, {"Kotlin", ""}, {"Scala", ""}, {"System Design", "Backend"}, {"Distributed Systems", "Backend"},
        {"SQL", ""}, {"PostgreSQL", "", "postgres"}, {"MySQL", ""}, {"MongoDB", ""}, {"Redis", "Backend"}, {"Oracle", ""}, {"SQL Server", ""}, {"Cassandra", "Backend"}, {"DynamoDB", "Backend"}, {"Elasticsearch", "Backend"}, {"OpenSearch", "Backend"},
        {"JavaScript", "Frontend"}, {"TypeScript", "Frontend"}, {"React", "Frontend", "react.js", "reactjs"}, {"Next.js", "Frontend", "nextjs"}, {"Angular", "Frontend"}, {"Vue", "Frontend", "vue.js", "vuejs"}, {"Redux", "Frontend"}, {"HTML", "Frontend", "html5"}, {"CSS", "Frontend", "css3"}, {"Tailwind", "Frontend", "tailwind css"}, {"Webpack", "Frontend"},
        {"Android", "Mobile"}, {"iOS", "Mobile"}, {"Swift", "Mobile"}, {"SwiftUI", "Mobile"}, {"Jetpack Compose", "Mobile"}, {"Flutter", "Mobile"}, {"Dart", "Mobile"}, {"React Native", "Mobile"},
        {"Python", ""}, {"Pandas", "Data"}, {"NumPy", "Data"}, {"Spark", "Data", "pyspark"}, {"Airflow", "Data"}, {"Hadoop", "Data"}, {"Hive", "Data"}, {"Snowflake", "Data"}, {"Databricks", "Data"}, {"dbt", "Data"}, {"BigQuery", "Data"}, {"Tableau", "Data"}, {"Power BI", "Data"}, {"Machine Learning", "Data"}, {"Deep Learning", "Data"}, {"TensorFlow", "Data"}, {"PyTorch", "Data"}, {"NLP", "Data"}, {"LLM", "Data", "llms"},
        {"AWS", ""}, {"GCP", "", "google cloud"}, {"Azure", ""}, {"Docker", ""}, {"Kubernetes", "", "k8s"}, {"Helm", "DevOps"}, {"Terraform", "DevOps"}, {"Ansible", "DevOps"}, {"Jenkins", "DevOps"}, {"GitHub Actions", ""}, {"CI/CD", ""}, {"Linux", "DevOps"}, {"Prometheus", "DevOps"}, {"Grafana", "DevOps"}, {"Splunk", ""}, {"Datadog", ""},
        {"Selenium", "Testing"}, {"Cypress", "Testing"}, {"Playwright", "Testing"}, {"TestNG", "Testing"}, {"Appium", "Testing"}, {"Postman", ""}, {"JUnit", ""}, {"Mockito", ""}, {"Git", ""}, {"Jira", ""}, {"Data Structures", ""}, {"HLD", ""}, {"LLD", ""}};
    private static final Map<String, Pattern> ROLE_WORDS = Map.of("Backend", w("backend|back-end|back end"), "Frontend", w("frontend|front-end|front end|ui developer"), "Full stack", w("full.?stack"), "Mobile", w("android|ios|mobile|flutter"),
            "Data", w("data (engineer|scientist|analyst)|machine learning engineer|ml engineer"), "DevOps", w("devops|sre|site reliability|cloud engineer|platform engineer"), "Testing", w("qa|sdet|test engineer|quality assurance|tester"));

    private static Pattern w(String s) { return Pattern.compile("\\b(" + s + ")\\b", Pattern.CASE_INSENSITIVE); }

    public static Parsed read(Source s, YearMonth today) {
        var lines = s.text.replace('\u00a0', ' ').lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        var parts = new LinkedHashMap<String, List<String>>();
        String at = "top";
        for (String l : lines) {
            String h = heading(l);
            if (h != null) at = h;
            else parts.computeIfAbsent(at, k -> new ArrayList<>()).add(l);
        }
        List<String> top = parts.getOrDefault("top", List.of()), head = top.subList(0, Math.min(top.size(), 12)), work = parts.getOrDefault("work", List.of());
        String all = String.join("\n", lines), header = String.join("\n", head);
        var links = new LinkedHashSet<>(s.links);
        var found = URL.matcher(EMAIL.matcher(header).replaceAll(" "));
        while (found.find()) links.add(found.group());

        var jobs = work(work);
        var profile = new Profile(name(head), first(EMAIL, header, all), phone(header), city(header), pick(links, "(?i).*linkedin\\.com/in/[^/]+.*"), github(links), portfolio(links), skills(parts.getOrDefault("skills", List.of()), all), jobs, projects(parts.getOrDefault("projects", List.of()), s.links), study(parts.getOrDefault("education", List.of())), "");
        return new Parsed(profile, years(jobs, all, today), role(jobs, all, profile.skills()), ranked(profile.skills(), all).stream().limit(8).toList());
    }

    private static String heading(String line) {
        String t = line.replaceAll("[:\\-–—_•|]+$", "").replaceAll("[^A-Za-z&/ -]", "").strip().toLowerCase(Locale.ROOT);
        // Some templates space the letters out: "E X P E R I E N C E".
        if (t.matches("([a-z] ){4,}[a-z]")) t = t.replace(" ", "");
        if (t.length() > 45 || t.isEmpty() || BULLET.matcher(line).find()) return null;
        for (var e : SECTIONS.entrySet()) if (t.matches(e.getValue())) return e.getKey();
        return null;
    }

    private static String first(Pattern p, String... places) {
        for (String s : places) { var m = p.matcher(s); if (m.find()) return m.group(); }
        return "";
    }

    private static String name(List<String> head) {
        for (String l : head) {
            String n = l.split("[|•·,]| {3,}|\\t")[0].strip();
            if (!n.matches("\\p{Lu}[\\p{L}.'’-]*( (\\p{Lu}[\\p{L}.'’-]*|de|da|van|von|bin|al))*") || n.length() < 3 || n.length() > 50 || n.split("\\s+").length > 5 || n.toLowerCase().matches(".*\\b(resume|curriculum|vitae|cv)\\b.*") || TITLE.matcher(n).find()) continue;
            if (n.equals(n.toUpperCase()))
                n = Arrays.stream(n.toLowerCase().split("\\s+")).map(x -> Character.toUpperCase(x.charAt(0)) + x.substring(1)).collect(Collectors.joining(" "));
            return n;
        }
        return "";
    }

    private static String phone(String header) {
        var m = PHONE.matcher(header);
        while (m.find()) { int n = m.group().replaceAll("\\D", "").length(); if (n >= 10 && n <= 14) return m.group().strip(); }
        return "";
    }

    private static String city(String header) {
        return CITIES.stream().filter(c -> Matcher.has(c, header)).max((a, b) -> a.length() - b.length()).orElse("");
    }

    private static String pick(Collection<String> links, String like) { return links.stream().filter(l -> l.matches(like)).findFirst().map(Resume::full).orElse(""); }
    private static String full(String l) { return (l.matches("(?i)https?://.*") ? l : "https://" + l).replaceAll("[/.]+$", ""); }

    /** The profile page, even when the resume links only to projects. */
    private static String github(Collection<String> links) {
        var p = Pattern.compile("(?i)github\\.com/([A-Za-z0-9-]+)");
        for (String l : links) { var m = p.matcher(l); if (m.find()) return "https://github.com/" + m.group(1); }
        return "";
    }

    private static String portfolio(Collection<String> links) {
        for (String l : links) {
            if (l.toLowerCase().startsWith("mailto:") || l.contains("@")) continue;
            String rest = l.replaceFirst("(?i)^https?://", ""), host = rest.split("[/?#]")[0].replaceFirst("(?i)^www\\.", "");
            boolean site = l.matches("(?i)https?://.*") || host.matches("(?i).*\\.(dev|me|io|in|app|site|tech|com|page|xyz|net|org|co|ai)");
            if (site && host.contains(".") && !host.matches("(?i)(node|next|vue|express|react|asp)\\.(js|net|io)") && !NOT_PORTFOLIO.matcher(host).find() && rest.replaceAll("/+$", "").chars().filter(c -> c == '/').count() <= 1) return full(l);
        }
        return "";
    }

    private static List<Profile.Work> work(List<String> lines) {
        var out = new ArrayList<Profile.Work>();
        var starts = new ArrayList<int[]>();
        int used = -1; // last line that already belongs to a job
        for (int i = 0; i < lines.size(); i++) {
            var m = RANGE.matcher(lines.get(i));
            if (BULLET.matcher(lines.get(i)).find() || !m.find()) continue;
            var pieces = new ArrayList<String>(pieces((lines.get(i).substring(0, m.start()) + "  " + lines.get(i).substring(m.end())).strip()));
            // Title and company can share the line with the dates, or sit on the lines just above or below.
            for (int back = i - 1; back > used && back >= i - 2 && !complete(pieces) && headline(lines.get(back)); back--) pieces.addAll(0, pieces(lines.get(back)));
            if (!complete(pieces) && i + 1 < lines.size() && headline(lines.get(i + 1)) && !RANGE.matcher(lines.get(i + 1)).find()) { pieces.addAll(pieces(lines.get(i + 1))); used = i + 1; }
            else used = i;
            String title = pieces.stream().filter(x -> TITLE.matcher(x).find()).findFirst().orElse(""), company = pieces.stream().filter(x -> !x.equals(title)).findFirst().orElse("");
            starts.add(new int[] {i, used});
            out.add(new Profile.Work(company, title, month(m.group(1), false), month(m.group(2), true)));
        }
        // The points under each job, up to the lines that introduce the next one.
        for (int k = 0; k < out.size(); k++) {
            int end = k + 1 < out.size() ? starts.get(k + 1)[0] : lines.size();
            var about = new ArrayList<String>();
            for (int i = Math.max(starts.get(k)[0], starts.get(k)[1]) + 1; i < end; i++) {
                String l = lines.get(i);
                if (BULLET.matcher(l).find()) about.add(BULLET.matcher(l).replaceFirst(""));
                else if (!about.isEmpty() && (Character.isLowerCase(l.charAt(0)) || !headline(l))) about.set(about.size() - 1, about.getLast() + " " + l);
                else if (about.isEmpty() && !headline(l)) about.add(l);
            }
            var w = out.get(k);
            out.set(k, new Profile.Work(w.company(), w.title(), w.from(), w.to(), w.now(), String.join("\n", about)));
        }
        return out;
    }

    private static boolean complete(List<String> p) { return p.size() > 1 && p.stream().anyMatch(x -> TITLE.matcher(x).find()); }
    private static boolean headline(String l) { return !BULLET.matcher(l).find() && l.length() < 110 && !l.endsWith(".") && !l.endsWith(";") && !Character.isLowerCase(l.charAt(0)); }

    private static List<String> pieces(String line) {
        String l = line;
        for (int i = 0; i < 2; i++) l = PLACE.matcher(l).replaceFirst("");
        return Arrays.stream(l.split("\\s*[|•·]\\s*|\\s+[–—-]\\s+|\\s{2,}|\\t|\\s+@\\s+|\\s+at\\s+|,\\s+")).map(x -> PLACE.matcher(x).replaceFirst("").replaceAll("^[\\s,()–-]+|[\\s,(–-]+$", "")).filter(x -> x.length() > 1 && !x.matches("(?i)india|full.?time|part.?time|contract|remote|hybrid|onsite")).toList();
    }

    /** As 2025-06, or empty for a job that is still going on. A bare year counts from January, or to December. */
    private static String month(String s, boolean end) {
        String t = s.toLowerCase(Locale.ROOT);
        if (t.matches("present|current|now|till date|to date|ongoing|today")) return "";
        var y = Pattern.compile("(\\d{2,4})$").matcher(t);
        if (!y.find()) return "";
        String year = y.group(1).length() == 2 ? "20" + y.group(1) : y.group(1);
        var n = Pattern.compile("^(\\d{1,2})[/.]").matcher(t);
        int i = n.find() ? Integer.parseInt(n.group(1)) : List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(t.substring(0, Math.min(3, t.length()))) + 1;
        return year + "-" + "%02d".formatted(i > 0 ? i : end ? 12 : 1);
    }

    /** Months in work, counting overlapping jobs once and leaving out internships. */
    static double years(List<Profile.Work> jobs, String all, YearMonth today) {
        var months = new java.util.HashSet<YearMonth>();
        for (var j : jobs) {
            if (j.from().isEmpty() || w("intern|internship|trainee|apprentice").matcher(j.title()).find()) continue;
            YearMonth from = YearMonth.parse(j.from()), to = j.to().isEmpty() ? today : YearMonth.parse(j.to());
            if (to.isAfter(today)) to = today;
            for (YearMonth m = from; !m.isAfter(to) && months.size() < 600; m = m.plusMonths(1)) months.add(m);
        }
        if (!months.isEmpty()) return Math.floor(months.size() / 12.0 * 10) / 10;
        var said = Pattern.compile("(\\d{1,2}(?:\\.\\d)?)\\s*\\+?\\s*(?:years?|yrs?)", Pattern.CASE_INSENSITIVE).matcher(all);
        return said.find() ? Double.parseDouble(said.group(1)) : 0;
    }

    private static final Pattern GRADE = Pattern.compile("(?i)\\b(?:c?gpa|percentage|score|marks|aggregate)\\b\\s*[:=–-]?\\s*(\\d{1,3}(?:\\.\\d+)?\\s*%?(?:\\s*/\\s*\\d{1,3}(?:\\.\\d+)?)?)|\\b(\\d{1,2}(?:\\.\\d+)?(?:\\s*/\\s*\\d{1,2}(?:\\.\\d+)?)?)\\s*c?gpa\\b|\\b(\\d{2}(?:\\.\\d+)?\\s*%)");
    /** Words that only stand in for a link. */
    private static final Pattern LINK_WORD = Pattern.compile("(?i)\\s*[\\[(]\\s*(github|git|link|live|demo|code|source|repo|website|url)( (link|demo|repo|code))?\\s*[\\])]\\s*");

    private static List<Profile.Project> projects(List<String> lines, List<String> links) {
        var out = new ArrayList<Profile.Project>();
        String name = null, tech = "";
        var about = new ArrayList<String>();
        for (int i = 0; i <= lines.size(); i++) {
            String l = i < lines.size() ? lines.get(i) : null;
            boolean bullet = l != null && BULLET.matcher(l).find();
            // A long line that does not end its sentence carries on in the next one, even when that starts with a capital.
            boolean wrapped = l != null && !bullet && !about.isEmpty() && (!headline(l) || (lines.get(i - 1).length() > 90 && !lines.get(i - 1).matches(".*[.;]$")));
            if (bullet) about.add(BULLET.matcher(l).replaceFirst(""));
            else if (wrapped) about.set(about.size() - 1, about.getLast() + " " + l);
            else if (l != null && name != null && about.isEmpty()) { if (headline(l)) tech = tech.isEmpty() ? l : tech + ", " + l; else about.add(l); }
            else {
                if (name != null) out.add(new Profile.Project(name, tech, "", String.join("\n", about)));
                if (l == null) break;
                about.clear();
                String[] two = titled(l);
                name = two[0]; tech = two[1];
            }
        }
        // Links are not part of the text, so they are given to projects only when there is exactly one for each.
        var repos = links.stream().filter(u -> u.matches("(?i)https?://(www\\.)?(github|gitlab)\\.com/[^/]+/[^/]+/?")).distinct().toList();
        if (repos.size() == out.size()) for (int i = 0; i < out.size(); i++) { var p = out.get(i); out.set(i, new Profile.Project(p.name(), p.tech(), full(repos.get(i)), p.about())); }
        return out;
    }

    /** Splits "Ledger Service [GitHub] Java 21, Docker" into its name and what it was built with. */
    private static String[] titled(String line) {
        String l = RANGE.matcher(line).replaceAll(" ").strip();
        String[] p = LINK_WORD.split(l, 2);
        if (p.length < 2 || p[1].isBlank()) p = p[0].strip().split("\\s*\\|\\s*|\\s+[–—-]\\s+|\\s{2,}|\\t", 2);
        if (p.length < 2 && p[0].contains(",")) {
            int from = -1;
            for (String[] s : SKILLS) { var m = word(s[0]).matcher(p[0]); if (m.find() && m.start() > 2 && (from < 0 || m.start() < from)) from = m.start(); }
            if (from > 0 && Arrays.stream(p[0].substring(from).split(",")).filter(x -> known(x.replaceAll("[\\d.]+\\+?$", "").strip()) != null).count() >= 2) p = new String[] {p[0].substring(0, from), p[0].substring(from)};
        }
        java.util.function.UnaryOperator<String> clean = x -> LINK_WORD.matcher(x).replaceAll(" ").replaceAll("^[\\s|,:(–—-]+|[\\s|,:(–—-]+$", "").strip();
        return new String[] {clean.apply(p[0]), p.length > 1 ? clean.apply(p[1]) : ""};
    }

    private static List<Profile.Study> study(List<String> lines) {
        var out = new ArrayList<Profile.Study>();
        String degree = "", school = "", years = "", grade = "";
        for (String line : lines) {
            String l = BULLET.matcher(line).replaceFirst("");
            var mark = GRADE.matcher(l);
            String g = mark.find() ? (mark.group(1) != null ? mark.group(1) : mark.group(2) != null ? mark.group(2) : mark.group(3)).strip() : "";
            var when = Pattern.compile("(?:" + MON + "[ ,]*)?(?:19|20)\\d{2}(?:\\s*(?:-|–|—|to)\\s*(?:(?:" + MON + "[ ,]*)?(?:19|20)?\\d{2}|present))?", Pattern.CASE_INSENSITIVE).matcher(l);
            String y = when.find() ? when.group() : "";
            String rest = (y.isEmpty() ? l : l.replace(y, " ")).replaceAll("(?i)[|•·(,\\s–-]*\\b(c?gpa|percentage|score|marks|aggregate)\\b.*", "").replaceAll("[\\s,|(–—•·-]+$", "").strip();
            String d = "", c = "";
            for (String x : rest.split("\\s*[|•·]\\s*|\\s+[–—-]\\s+|\\s{2,}|,\\s+")) {
                if (c.isEmpty() && SCHOOL.matcher(x).find()) c = x.strip();
                else if (DEGREE.matcher(x).find()) d = d.isEmpty() ? x.strip() : d + ", " + x.strip();
            }
            // A second degree or school starts the next entry.
            if ((!d.isEmpty() && !degree.isEmpty()) || (!c.isEmpty() && !school.isEmpty())) { out.add(new Profile.Study(school, degree, years, grade)); degree = school = years = grade = ""; }
            if (!g.isEmpty() && grade.isEmpty()) grade = g;
            if (!d.isEmpty()) degree = d;
            if (!c.isEmpty()) school = c;
            if (!y.isEmpty() && years.isEmpty() && !(degree + school).isEmpty()) years = y.replaceAll("\\s*(-|–|—|to)\\s*", " – ");
        }
        if (!(degree + school).isEmpty()) out.add(new Profile.Study(school, degree, years, grade));
        return out;
    }

    /** Every skill this text names, in the spelling used everywhere else. */
    public static List<String> named(String text) { return skills(List.of(), text); }

    private static Pattern word(String s) { return Pattern.compile("(?<![\\w.])" + Pattern.quote(s) + "(?!\\w|[ -](?:style|like)\\b)" + (s.equals("Spring") ? "(?! ?(boot|security))" : ""), Pattern.CASE_INSENSITIVE); }

    /** The usual spelling of a skill, or null when it is not one we know. */
    private static String known(String x) {
        String bare = x.replaceFirst("(?i)^(apache|amazon|microsoft|google|oracle) (?=\\S)", "");
        for (String t : List.of(x, bare)) for (String[] s : SKILLS) for (int k = 0; k < s.length; k++) if (k != 1 && s[k].equalsIgnoreCase(t)) return s[0];
        return null;
    }

    private static final Pattern LABEL = Pattern.compile("^[A-Z][\\w &/,()+.-]{1,60}?\\s*:\\s*");

    /** Everything written in the skills section, as it is written there. The person chose those words, so none are dropped. */
    private static List<String> listed(List<String> section) {
        boolean labels = section.stream().anyMatch(l -> LABEL.matcher(l).find());
        var text = new StringBuilder();
        for (int i = 0; i < section.size(); i++) {
            String l = section.get(i), before = i == 0 ? "" : section.get(i - 1);
            boolean start = BULLET.matcher(l).find() || LABEL.matcher(BULLET.matcher(l).replaceFirst("")).find();
            boolean goesOn = !start && (labels || before.endsWith(",") || (before.contains(",") && before.length() > 90));
            text.append(goesOn ? " " : "\n").append(LABEL.matcher(BULLET.matcher(l).replaceFirst("")).replaceFirst(""));
        }
        var out = new LinkedHashSet<String>();
        for (String raw : text.toString().replace('(', ',').replace(')', ',').split("\\s*[,;|•·\\n\\t]\\s*")) {
            String x = raw.replaceFirst("(?i)^(and|etc)\\b\\.?\\s*", "").replaceAll("^[\\s:–—-]+|[\\s.:–—-]+$", "").strip();
            if (x.length() < 2 && !x.equals("C") && !x.equals("R") || x.length() > 50 || x.split("\\s+").length > 6 || !x.matches(".*\\p{L}.*")) continue;
            String[] parts = x.split("\\s*/\\s*");
            if (known(x) != null) out.add(known(x));
            else if (parts.length > 1 && Arrays.stream(parts).allMatch(p -> known(p) != null)) for (String p : parts) out.add(known(p));
            // "Java 17" is Java.
            else if (known(x.replaceAll("\\s+[\\d.]+\\+?$", "")) != null) out.add(known(x.replaceAll("\\s+[\\d.]+\\+?$", "")));
            else if (out.stream().noneMatch(x::equalsIgnoreCase)) out.add(x);
        }
        return List.copyOf(out);
    }

    private static List<String> skills(List<String> section, String all) {
        String listed = String.join("\n", section);
        var out = new LinkedHashSet<String>(listed(section));
        for (String where : List.of(listed, all)) {
            var at = new TreeMap<Integer, String>();
            for (String[] s : SKILLS) {
                // "Go" is also an everyday word, so it counts only in the skills list and with its capital.
                if (s[0].equals("Go") && !Matcher.has("golang", where)) { var g = Pattern.compile("\\bGo\\b").matcher(listed); if (g.find()) at.putIfAbsent(g.start() * 200, "Go"); continue; }
                int i = Integer.MAX_VALUE;
                for (int k = 0; k < s.length; k++) if (k != 1) { var m = word(s[k]).matcher(where); if (m.find()) i = Math.min(i, m.start()); }
                if (i != Integer.MAX_VALUE) { int key = i * 200; while (at.containsKey(key)) key++; at.put(key, s[0]); }
            }
            out.addAll(at.values());
        }
        return List.copyOf(out);
    }

    /** Skills the person actually writes about, most mentioned first. General words and tools come last. */
    private static List<String> ranked(List<String> skills, String all) {
        var tools = List.of("Git", "Jira", "Postman", "HLD", "LLD", "JUnit", "Mockito", "Spring", "JPA", "SQL", "Data Structures", "CDC");
        var count = new LinkedHashMap<String, Integer>();
        for (String s : skills) { int n = 0; var m = Pattern.compile("(?<![\\w.])" + Pattern.quote(s) + "(?!\\w)", Pattern.CASE_INSENSITIVE).matcher(all); while (m.find()) n++; count.put(s, tools.contains(s) ? 0 : n); }
        return skills.stream().sorted((a, b) -> count.get(b) - count.get(a)).toList();
    }

    private static String role(List<Profile.Work> jobs, String all, List<String> skills) {
        var points = new LinkedHashMap<String, Integer>();
        String titles = jobs.stream().map(Profile.Work::title).collect(Collectors.joining("\n"));
        for (var e : ROLE_WORDS.entrySet()) points.merge(e.getKey(), (int) (6 * e.getValue().matcher(titles).results().count() + 3 * Math.min(3, e.getValue().matcher(all).results().count())), Integer::sum);
        for (String[] s : SKILLS) if (!s[1].isEmpty() && skills.contains(s[0])) points.merge(s[1], 1, Integer::sum);
        int back = points.get("Backend"), front = points.get("Frontend");
        if (back >= 5 && front >= 5 && Math.abs(back - front) <= 3) return "Full stack";
        return points.entrySet().stream().max(Map.Entry.comparingByValue()).filter(e -> e.getValue() > 0).map(Map.Entry::getKey).orElse("");
    }
}
