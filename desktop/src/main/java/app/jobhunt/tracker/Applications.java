package app.jobhunt.tracker;

import app.jobhunt.common.Settings;
import app.jobhunt.common.SettingsStore;
import app.jobhunt.database.Database;
import app.jobhunt.jobs.Boards;
import app.jobhunt.jobs.JobStore;
import app.jobhunt.jobs.Matcher;
import app.jobhunt.notification.Reminders;
import app.jobhunt.profile.Resumes;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything the person has saved, sent or heard back about, and its history. */
public final class Applications {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Database db;
    private final SettingsStore settings;
    private final JobStore jobs;
    private final Reminders reminders;
    private final Resumes resumes;

    public static final List<String> STATUSES = List.of("new", "saved", "draft", "applied", "assessment", "interview", "offer", "rejected", "ignored");

    private static final Set<String> NOT_SENT = Set.of("new", "saved", "draft", "ignored");

    public static final List<String> CHANNELS = List.of("company", "linkedin", "naukri", "email", "referral", "other");

    /** The person has already applied to the same company and title. */
    public static final class Duplicate extends RuntimeException {
        public Duplicate(String message) { super(message); }
    }

    public Applications(Database db, SettingsStore settings, JobStore jobs, Reminders reminders, Resumes resumes) { this.resumes = resumes; this.db = db; this.settings = settings; this.jobs = jobs; this.reminders = reminders; }

    public Map<String, Object> job(long id) throws SQLException, IOException {
        synchronized (db) {
            var r = db.rows("SELECT * FROM jobs WHERE id=?", id);
            if (r.isEmpty()) return null;
            jobs.fits(r);
            jobs.explain(r, true);
            var j = r.getFirst();
            var was = db.rows("SELECT at, answers FROM sent WHERE job_id=?", id);
            if (!was.isEmpty()) { j.put("sentAt", was.getFirst().get("at")); j.put("sentAnswers", JSON.readTree((String) was.getFirst().get("answers"))); }
            String ready = db.get("prepare:" + id);
            if (ready != null) j.put("prepare", JSON.readTree(ready));
            j.put("openJobs", db.count("SELECT COUNT(*) AS n FROM jobs WHERE source=? AND board=? AND is_open=1", j.get("source"), j.get("board")));
            j.put("resume", resumes.choice(j));
            j.put("full", full((String) j.get("company"), j.get("applied_on") == null ? 0 : id));
            j.put("canFill", Boards.CAN_FILL.contains(j.get("source")));
            String word = Matcher.firstWord((String) j.get("company"));
            j.put("tasks", reminders.all().stream().filter(t -> t.get("done") == null && (id == (t.get("job_id") instanceof Number n ? n.longValue() : -1) || (t.get("who") instanceof String w && !word.isEmpty() && Matcher.firstWord(w).equals(word)))).toList());
            j.put("history", db.rows("SELECT at, status, note FROM events WHERE job_id=? ORDER BY at DESC, rowid DESC", id));
            return r.getFirst();
        }
    }

    public void mark(long id, String status, String notes, String channel, boolean force) throws SQLException, IOException {
        synchronized (db) {
            checkStatus(status);
            var job = job(id);
            if (job == null) throw new IllegalArgumentException("That job is no longer in the tracker.");
            boolean sent = !NOT_SENT.contains(status);
            String appliedOn = (String) job.get("applied_on");
            if (sent && appliedOn == null && !force) { warnIfApplied((String) job.get("company"), (String) job.get("title")); warnIfFull((String) job.get("company")); }
            if (sent && appliedOn == null) appliedOn = LocalDate.now().toString();
            if (!sent && !status.equals("ignored")) appliedOn = null;
            String on = appliedOn;
            Settings s = settings.load();
            db.atomically(() -> {
                db.run("UPDATE jobs SET status=?, reason='', applied_on=?, notes=COALESCE(?, notes), channel=COALESCE(?, channel, ?) WHERE id=?", status, on, notes, channel(channel), sent ? "company" : null, id);
                if (!status.equals(job.get("status"))) db.run("INSERT INTO events VALUES(?,?,?,?)", id, Database.now(), status, "");
                jobs.rejudge(s);
                return null;
            });
        }
    }

    /** Adds an application made elsewhere, such as on LinkedIn. */
    public long add(Map<String, String> f, boolean force) throws SQLException, IOException {
        synchronized (db) {
            Settings s = settings.load();
            return db.atomically(() -> { long id = insertManual(f, force, ""); jobs.rejudge(s); return id; });
        }
    }

    private long insertManual(Map<String, String> f, boolean force, String note) throws SQLException {
        String company = f.getOrDefault("company", "").strip(), title = f.getOrDefault("title", "").strip(), url = f.getOrDefault("url", "").strip();
        String status = f.getOrDefault("status", "").strip().toLowerCase(), on = f.getOrDefault("applied_on", "").strip();
        if (status.isEmpty()) status = "applied";
        checkStatus(status);
        if (company.isEmpty() || title.isEmpty()) throw new IllegalArgumentException("Company and title are both needed.");
        if (!url.isEmpty() && !url.matches("(?i)https?://.+")) throw new IllegalArgumentException("The link must start with http:// or https://");
        if (NOT_SENT.contains(status)) on = null;
        else {
            try { on = (on.isEmpty() ? LocalDate.now() : LocalDate.parse(on)).toString(); }
            catch (DateTimeParseException e) { throw new IllegalArgumentException("Write the date as YYYY-MM-DD, such as 2026-12-25."); }
            if (!force) { warnIfApplied(company, title); try { warnIfFull(company); } catch (IOException e) { throw new IllegalStateException(e); } }
        }
        db.run("INSERT INTO jobs(source,board,ext_id,company,title,location,url,description,posted,score,status,applied_on,notes,first_seen,channel) VALUES('manual','',?,?,?,?,?,'','',0,?,?,?,?,?)",
                java.util.UUID.randomUUID().toString(), company, title, f.getOrDefault("location", ""), url, status, on, f.getOrDefault("notes", ""), Database.now(), channel(f.get("channel")));
        long id = ((Number) db.rows("SELECT last_insert_rowid() AS id").getFirst().get("id")).longValue();
        // An application added late belongs to the day it was made, not to today.
        db.run("INSERT INTO events VALUES(?,?,?,?)", id, on == null || on.equals(LocalDate.now().toString()) ? Database.now() : on + "T12:00:00", status, note);
        return id;
    }

    /** CSV with the columns company, title, and optionally applied_on, status, url, location, notes. */
    public Map<String, Object> importCsv(String csv) throws SQLException, IOException {
        synchronized (db) {
            var table = Csv.parse(csv);
            if (table.isEmpty()) throw new IllegalArgumentException("That file is empty.");
            var head = table.getFirst().stream().map(h -> h.strip().toLowerCase()).toList();
            if (!head.contains("company") || !head.contains("title")) throw new IllegalArgumentException("The first line must name the columns company and title.");
            Settings s = settings.load();
            return db.atomically(() -> {
                var seen = new HashSet<String>();
                for (var r : db.rows("SELECT company, title FROM jobs WHERE status NOT IN ('new','skipped')")) seen.add(Matcher.key((String) r.get("company"), (String) r.get("title")));
                int added = 0, already = 0;
                var problems = new ArrayList<String>();
                for (int i = 1; i < table.size(); i++) {
                    var line = table.get(i);
                    if (line.stream().allMatch(String::isBlank)) continue;
                    var f = new LinkedHashMap<String, String>();
                    for (int c = 0; c < head.size() && c < line.size(); c++) f.put(head.get(c), line.get(c).replaceFirst("^'(?=[=+\\-@])", ""));
                    if (seen.contains(Matcher.key(f.get("company"), f.get("title")))) { already++; continue; }
                    try {
                        insertManual(f, true, "Imported");
                        seen.add(Matcher.key(f.get("company"), f.get("title")));
                        added++;
                    } catch (IllegalArgumentException e) {
                        problems.add("Row " + (i + 1) + ": " + e.getMessage());
                    }
                }
                jobs.rejudge(s);
                return Map.of("added", added, "already", already, "problems", problems);
            });
        }
    }

    /** The same columns that importCsv reads. */
    public String exportCsv() throws SQLException {
        synchronized (db) {
            var b = new StringBuilder(Csv.line("company", "title", "applied_on", "status", "channel", "location", "url", "notes"));
            for (var r : db.rows("SELECT * FROM jobs WHERE status NOT IN ('new','skipped') ORDER BY applied_on DESC, id DESC"))
                b.append(Csv.line(r.get("company"), r.get("title"), r.get("applied_on"), r.get("status"), r.get("channel"), r.get("location"), r.get("url"), r.get("notes")));
            return b.toString();
        }
    }

    public Map<String, Object> counts() throws SQLException {
        synchronized (db) {
            var by = new LinkedHashMap<String, Object>();
            for (var r : db.rows("SELECT status, COUNT(*) AS n FROM jobs WHERE status NOT IN ('new','skipped') OR is_open=1 GROUP BY status")) by.put((String) r.get("status"), r.get("n"));
            var out = new LinkedHashMap<String, Object>();
            out.put("status", by);
            out.put("appliedWeek", db.rows("SELECT COUNT(*) AS n FROM jobs WHERE applied_on >= ?", LocalDate.now().minusDays(6).toString()).getFirst().get("n"));
            out.put("appliedToday", db.count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on = ?", LocalDate.now().toString()));
            out.put("skipReasons", db.rows("SELECT reason, COUNT(*) AS n FROM jobs WHERE status='skipped' AND is_open=1 GROUP BY reason ORDER BY n DESC LIMIT 12"));
            return out;
        }
    }

    public List<Map<String, Object>> toApply() throws SQLException {
        synchronized (db) {
            return db.rows("SELECT id, source, board, ext_id, company, title, min_years, description FROM jobs WHERE status IN ('saved','draft') AND source<>'manual' AND is_open=1 ORDER BY source NOT IN ('greenhouse','lever','ashby'), score DESC, id DESC");
        }
    }

    public int sentToday() throws SQLException { synchronized (db) { return db.count("SELECT COUNT(*) AS n FROM sent WHERE at > ?", LocalDate.now().atStartOfDay().toString()); } }

    /** The day the person applied to the same company and title, or null. */
    public String appliedBefore(String company, String title) throws SQLException {
        synchronized (db) {
            for (var r : db.rows("SELECT company, title, applied_on FROM jobs WHERE applied_on IS NOT NULL"))
                if (Matcher.key((String) r.get("company"), (String) r.get("title")).equals(Matcher.key(company, title))) return (String) r.get("applied_on");
            return null;
        }
    }

    private void move(long id, String status, String on) throws SQLException {
        db.run("UPDATE jobs SET status=?, reason='', applied_on=COALESCE(?, applied_on), channel=COALESCE(channel, ?) WHERE id=?", status, on, on == null ? null : "company", id);
        db.run("INSERT INTO events VALUES(?,?,?,?)", id, Database.now(), status, on == null ? "" : "Sent by jobHunt");
    }

    /** Puts a job under To apply, unless it is further along already. */
    public void keep(long id) throws SQLException {
        synchronized (db) {
            db.atomically(() -> { if (!db.rows("SELECT 1 AS x FROM jobs WHERE id=? AND status IN ('new','skipped','ignored')", id).isEmpty()) move(id, "saved", null); return null; });
        }
    }

    public void draft(long id) throws SQLException {
        synchronized (db) {
            db.atomically(() -> { if (db.rows("SELECT 1 AS x FROM jobs WHERE id=? AND (status='draft' OR applied_on IS NOT NULL)", id).isEmpty()) move(id, "draft", null); return null; });
        }
    }

    public void sent(long id, Map<String, String> answers) throws SQLException {
        synchronized (db) {
            db.atomically(() -> {
                try { db.run("INSERT INTO sent VALUES(?,?,?) ON CONFLICT(job_id) DO UPDATE SET at=excluded.at, answers=excluded.answers", id, Database.now(), JSON.writeValueAsString(answers)); }
                catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
                move(id, "applied", LocalDate.now().toString());
                return null;
            });
            try { jobs.rejudge(settings.load()); } catch (IOException e) { throw new IllegalStateException(e); }
        }
    }

    /** The person's own preparation for one interview: their examples, and what they have ticked off. */
    public void prepare(long id, String json) throws SQLException {
        synchronized (db) {
            if (json.length() > 50_000) throw new IllegalArgumentException("That is too long to keep.");
            db.put("prepare:" + id, json);
        }
    }

    /** "10 open applications at Amazon..." when the person's own limit for this company is reached, or null. */
    public String full(String company, long except) throws SQLException, IOException {
        synchronized (db) {
            String c = " " + Matcher.norm(company) + " ";
            for (var cap : settings.load().caps().entrySet()) {
                String name = " " + Matcher.norm(cap.getKey()) + " ";
                if (!c.contains(name)) continue;
                long open = db.rows("SELECT id, company FROM jobs WHERE status IN ('applied','assessment','interview') AND id<>?", except).stream().filter(r -> (" " + Matcher.norm((String) r.get("company")) + " ").contains(name)).count();
                if (open >= cap.getValue()) return "You have " + open + (open == 1 ? " open application at " : " open applications at ") + company + ", and your limit is " + cap.getValue() + ".";
            }
            return null;
        }
    }

    private void warnIfFull(String company) throws SQLException, IOException { String f = full(company, 0); if (f != null) throw new Duplicate(f); }

    private void warnIfApplied(String company, String title) throws SQLException {
        String on = appliedBefore(company, title);
        if (on != null) throw new Duplicate("You already applied to " + title + " at " + company + " on " + on + ".");
    }

    private static String channel(String c) {
        if (c == null || c.isBlank()) return null;
        if (!CHANNELS.contains(c.strip().toLowerCase())) throw new IllegalArgumentException("Unknown channel \"" + c + "\". Use one of: " + String.join(", ", CHANNELS) + ".");
        return c.strip().toLowerCase();
    }

    private static void checkStatus(String status) {
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("Unknown status \"" + status + "\". Use one of: " + String.join(", ", STATUSES.subList(1, STATUSES.size())) + ".");
    }
}
