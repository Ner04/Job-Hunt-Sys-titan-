package app.jobhunt.profile;

import app.jobhunt.database.Database;
import app.jobhunt.jobs.Companies;
import app.jobhunt.jobs.Matcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The main resume, and others kept for certain kinds of job. The main one has id 0 and is the one the profile was read from. */
public final class Resumes {
    /** sendAs is the name the employer sees. why is empty for the main resume. */
    public record Pick(long id, String name, Path file, String sendAs, String why) {}

    private final Database db;
    private final ProfileStore profiles;
    private final Path dir;

    public Resumes(Database db, ProfileStore profiles, Path dir) { this.db = db; this.profiles = profiles; this.dir = dir; }

    private Path main() { for (String f : List.of("resume.pdf", "resume.docx")) if (Files.exists(dir.resolve(f))) return dir.resolve(f); return null; }

    public boolean any() { return main() != null; }

    public List<Map<String, Object>> all() throws SQLException, IOException {
        var out = new ArrayList<Map<String, Object>>();
        var p = profiles.load();
        if (any()) out.add(row(0, p == null || p.resume().isBlank() ? "Resume" : p.resume(), ""));
        synchronized (db) { for (var r : db.rows("SELECT id, name, words FROM resumes ORDER BY id")) out.add(row(((Number) r.get("id")).longValue(), (String) r.get("name"), (String) r.get("words"))); }
        return out;
    }

    private static Map<String, Object> row(long id, String name, String words) { var m = new LinkedHashMap<String, Object>(); m.put("id", id); m.put("name", name); m.put("words", words); return m; }

    private static String words(String s) {
        var l = Arrays.stream((s == null ? "" : s).split("[,\\n]")).map(String::strip).filter(x -> !x.isEmpty()).distinct().toList();
        if (l.isEmpty()) throw new IllegalArgumentException("Say which jobs this resume is for, such as payments, fintech, bank.");
        if (l.size() > 40 || l.stream().anyMatch(x -> x.length() > 60)) throw new IllegalArgumentException("Use fewer and shorter words.");
        return String.join(", ", l);
    }

    private static String name(String s) {
        s = s == null ? "" : s.strip();
        if (s.isEmpty() || s.length() > 200) throw new IllegalArgumentException("Give this resume a name.");
        return s;
    }

    public void add(String name, String words, byte[] file) throws SQLException, IOException {
        Resume.open(file); // refuses anything that is not a readable PDF or Word file
        String n = name(name), w = words(words), f = java.util.UUID.randomUUID() + (file[0] == '%' ? ".pdf" : ".docx");
        Files.createDirectories(dir.resolve("resumes"));
        Files.write(dir.resolve("resumes").resolve(f), file);
        synchronized (db) { db.run("INSERT INTO resumes(name, file, words) VALUES(?,?,?)", n, f, w); }
    }

    public void change(long id, String name, String words) throws SQLException { synchronized (db) { db.run("UPDATE resumes SET name=?, words=? WHERE id=?", name(name), words(words), id); } }

    public void remove(long id) throws SQLException, IOException {
        synchronized (db) {
            for (var r : db.rows("SELECT file FROM resumes WHERE id=?", id)) Files.deleteIfExists(dir.resolve("resumes").resolve((String) r.get("file")));
            db.run("DELETE FROM resumes WHERE id=?", id);
        }
    }

    /** The person's own choice for one job. Null goes back to choosing by its words. */
    public void choose(long job, Long id) throws SQLException { db.put("resume:" + job, id == null ? null : String.valueOf(id)); }

    public Pick byId(long id, String why) throws SQLException, IOException {
        if (id != 0) synchronized (db) {
            for (var r : db.rows("SELECT name, file FROM resumes WHERE id=?", id)) return pick(id, (String) r.get("name"), dir.resolve("resumes").resolve((String) r.get("file")), why);
        }
        Path f = main();
        if (f == null) throw new IllegalArgumentException("Add your resume under Profile first.");
        var p = profiles.load();
        return pick(0, p == null || p.resume().isBlank() ? "Resume" : p.resume(), f, "");
    }

    private static Pick pick(long id, String name, Path file, String why) {
        String end = file.toString().endsWith(".pdf") ? ".pdf" : ".docx", clean = name.replaceAll("(?i)\\.(pdf|docx)$", "").replaceAll("[^\\p{L}\\p{N} ._-]", "").strip();
        return new Pick(id, name, file, (clean.isEmpty() ? "Resume" : clean) + end, why);
    }

    /** The resume for this job: chosen by hand, or the one whose words fit best, or the main one. */
    public Pick pick(Map<String, Object> job) throws SQLException, IOException {
        String own = job.get("id") instanceof Number n ? db.get("resume:" + n.longValue()) : null;
        if (own != null) return byId(Long.parseLong(own), "you chose it for this job");
        var c = Companies.of(String.valueOf(job.get("company")));
        String head = job.get("title") + " " + job.get("company") + " " + (c == null ? "" : c.field()), text = job.get("description") instanceof String d ? d.toLowerCase() : "";
        long best = 0; int most = 0; String why = "";
        List<Map<String, Object>> rows;
        synchronized (db) { rows = db.rows("SELECT id, words FROM resumes ORDER BY id"); }
        for (var r : rows) {
            int score = 0, said = 0; String first = null;
            for (String w : ((String) r.get("words")).split(", ")) {
                if (Matcher.has(w, head)) { score += 10; if (first == null) first = w; }
                int n = count(w.toLowerCase(), text);
                if (n > 0) { said += n; if (first == null) first = w; }
            }
            // One passing mention does not make it that kind of job.
            if (said >= 3) score += Math.min(9, said);
            if (score > most) { most = score; best = ((Number) r.get("id")).longValue(); why = "this job is about " + first; }
        }
        return byId(best, why);
    }

    private static int count(String word, String text) { int n = 0; for (int i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + word.length())) n++; return n; }

    public Map<String, Object> choice(Map<String, Object> job) throws SQLException, IOException {
        if (!any()) return null;
        var p = pick(job);
        return Map.of("id", p.id(), "name", p.name(), "why", p.why());
    }
}
