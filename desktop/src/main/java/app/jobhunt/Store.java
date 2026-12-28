package app.jobhunt;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The tracker. One SQLite file, one connection, one caller at a time. */
public final class Store implements AutoCloseable {
    static final List<String> STATUSES = List.of("new", "saved", "draft", "applied", "assessment", "interview", "offer", "rejected", "ignored");
    private static final Set<String> NOT_SENT = Set.of("new", "saved", "draft", "ignored");

    /** The person has already applied to the same company and title. */
    static final class Duplicate extends RuntimeException {
        Duplicate(String message) { super(message); }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private final Connection db;

    Store(Path file) throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement s = db.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA busy_timeout=5000");
            s.execute("""
                    CREATE TABLE IF NOT EXISTS jobs(
                      id INTEGER PRIMARY KEY, source TEXT NOT NULL, board TEXT NOT NULL, ext_id TEXT NOT NULL, company TEXT NOT NULL,
                      title TEXT NOT NULL, location TEXT, url TEXT, description TEXT, posted TEXT, min_years INTEGER, score INTEGER,
                      status TEXT NOT NULL, reason TEXT, is_open INTEGER NOT NULL DEFAULT 1, first_seen TEXT, applied_on TEXT, notes TEXT,
                      UNIQUE(source, board, ext_id))""");
            s.execute("CREATE INDEX IF NOT EXISTS jobs_status ON jobs(status, score)");
            s.execute("CREATE TABLE IF NOT EXISTS events(job_id INTEGER NOT NULL, at TEXT NOT NULL, status TEXT NOT NULL, note TEXT)");
            s.execute("CREATE TABLE IF NOT EXISTS boards(source TEXT, board TEXT, jobs INTEGER, error TEXT, PRIMARY KEY(source, board))");
            s.execute("CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT)");
            s.execute("CREATE TABLE IF NOT EXISTS mail(id INTEGER PRIMARY KEY, key TEXT NOT NULL UNIQUE, at TEXT NOT NULL, addr TEXT, subject TEXT, kind TEXT NOT NULL, who TEXT, title TEXT, channel TEXT, reply INTEGER, n INTEGER, due TEXT, handled INTEGER NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS tasks(id INTEGER PRIMARY KEY, title TEXT NOT NULL, kind TEXT NOT NULL, due TEXT, who TEXT, mail_id INTEGER, job_id INTEGER, created TEXT NOT NULL, done TEXT, told INTEGER NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS answers(id INTEGER PRIMARY KEY, key TEXT NOT NULL UNIQUE, q TEXT NOT NULL, a TEXT NOT NULL, used INTEGER NOT NULL DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS sent(job_id INTEGER PRIMARY KEY, at TEXT NOT NULL, answers TEXT NOT NULL)");
            try (var r = s.executeQuery("SELECT COUNT(*) FROM pragma_table_info('jobs') WHERE name='channel'")) {
                if (r.next() && r.getInt(1) == 0) try (Statement a = db.createStatement()) { a.execute("ALTER TABLE jobs ADD COLUMN channel TEXT"); }
            }
        }
    }

    private PreparedStatement prep(String sql, Object... args) throws SQLException {
        PreparedStatement p = db.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    private int run(String sql, Object... args) throws SQLException {
        try (var p = prep(sql, args)) { return p.executeUpdate(); }
    }

    private List<Map<String, Object>> rows(String sql, Object... args) throws SQLException {
        try (var p = prep(sql, args); var r = p.executeQuery()) {
            var out = new ArrayList<Map<String, Object>>();
            var meta = r.getMetaData();
            while (r.next()) {
                var row = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= meta.getColumnCount(); i++) row.put(meta.getColumnLabel(i), r.getObject(i));
                out.add(row);
            }
            return out;
        }
    }

    private interface Work<T> { T go() throws SQLException; }

    private <T> T atomically(Work<T> work) throws SQLException {
        db.setAutoCommit(false);
        try {
            T out = work.go();
            db.commit();
            return out;
        } catch (SQLException | RuntimeException e) {
            db.rollback();
            throw e;
        } finally {
            db.setAutoCommit(true);
        }
    }

    synchronized String get(String k) throws SQLException {
        var r = rows("SELECT v FROM kv WHERE k=?", k);
        return r.isEmpty() ? null : (String) r.getFirst().get("v");
    }

    synchronized void put(String k, String v) throws SQLException {
        run("INSERT INTO kv VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, v);
    }

    synchronized Settings settings() throws SQLException, IOException {
        String saved = get("settings");
        if (saved != null) return JSON.readValue(saved, Settings.class);
        try (var in = Store.class.getResourceAsStream("/defaults.json")) { return JSON.readValue(in, Settings.class); }
    }

    synchronized void saveSettings(Settings s) throws SQLException, IOException {
        s.check();
        String json = JSON.writeValueAsString(s);
        atomically(() -> { put("settings", json); rejudge(s); return null; });
    }

    private Set<String> applied() throws SQLException {
        var keys = new HashSet<String>();
        for (var r : rows("SELECT company, title FROM jobs WHERE applied_on IS NOT NULL")) keys.add(Matcher.key((String) r.get("company"), (String) r.get("title")));
        return keys;
    }

    /** Applies the current rules to jobs the person has not acted on, without downloading anything. */
    private void rejudge(Settings s) throws SQLException {
        var applied = applied();
        try (var up = db.prepareStatement("UPDATE jobs SET status=?, reason=?, min_years=?, score=? WHERE id=?")) {
            for (var r : rows("SELECT * FROM jobs WHERE status IN ('new','skipped') AND source<>'manual'")) {
                var v = Matcher.judge(new Job("", "", "", (String) r.get("company"), (String) r.get("title"), (String) r.get("location"), "",
                        (String) r.get("description"), ""), s, applied);
                up.setString(1, v.status()); up.setString(2, v.reason()); up.setObject(3, v.minYears()); up.setInt(4, v.score()); up.setObject(5, r.get("id"));
                up.addBatch();
            }
            up.executeBatch();
        }
    }

    /** Saves one board's current list and returns how many new matches it brought. */
    synchronized int saveBoard(String source, String board, List<Job> jobs, Settings s) throws SQLException {
        return atomically(() -> {
            var applied = applied();
            var known = new LinkedHashMap<String, Map<String, Object>>();
            for (var r : rows("SELECT id, ext_id, status FROM jobs WHERE source=? AND board=?", source, board)) known.put((String) r.get("ext_id"), r);
            run("UPDATE jobs SET is_open=0 WHERE source=? AND board=?", source, board);
            int fresh = 0;
            for (Job j : jobs) {
                var old = known.get(j.extId());
                if (old != null && !Set.of("new", "skipped").contains(old.get("status"))) {
                    run("UPDATE jobs SET is_open=1 WHERE id=?", old.get("id"));
                    continue;
                }
                var v = Matcher.judge(j, s, applied);
                run("""
                        INSERT INTO jobs(source,board,ext_id,company,title,location,url,description,posted,min_years,score,status,reason,first_seen)
                        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        ON CONFLICT(source,board,ext_id) DO UPDATE SET title=excluded.title, location=excluded.location, url=excluded.url,
                          description=excluded.description, min_years=excluded.min_years, score=excluded.score, status=excluded.status,
                          reason=excluded.reason, is_open=1""",
                        source, board, j.extId(), j.company(), j.title(), j.location(), j.url(), j.description(), j.posted(),
                        v.minYears(), v.score(), v.status(), v.reason(), now());
                if (old == null && v.status().equals("new")) fresh++;
            }
            run("UPDATE boards SET jobs=?, error=NULL WHERE source=? AND board=?", jobs.size(), source, board);
            return fresh;
        });
    }

    synchronized void boardFailed(String source, String board, String error) throws SQLException {
        run("UPDATE boards SET error=? WHERE source=? AND board=?", error, source, board);
    }

    synchronized void addBoard(String source, String board, int jobs) throws SQLException {
        run("INSERT OR IGNORE INTO boards(source,board,jobs) VALUES(?,?,?)", source, board, jobs);
    }

    synchronized void removeBoard(String source, String board) throws SQLException {
        atomically(() -> {
            run("DELETE FROM boards WHERE source=? AND board=?", source, board);
            // Anything the person acted on stays in the tracker.
            return run("DELETE FROM jobs WHERE source=? AND board=? AND status IN ('new','skipped')", source, board);
        });
    }

    synchronized List<Map<String, Object>> boards() throws SQLException {
        return rows("""
                SELECT b.source, b.board, b.jobs, b.error, (SELECT company FROM jobs j WHERE j.source=b.source AND j.board=b.board LIMIT 1) AS name,
                  (SELECT COUNT(*) FROM jobs j WHERE j.source=b.source AND j.board=b.board AND j.status='new' AND j.is_open=1) AS matches
                FROM boards b ORDER BY matches DESC, b.board""");
    }

    private static final String LIST = "SELECT id, source, company, title, location, url, posted, min_years, score, status, reason, is_open, first_seen, applied_on, notes, channel, "
            + "EXISTS(SELECT 1 FROM jobs o WHERE o.source=jobs.source AND o.board=jobs.board AND o.source<>'manual' AND o.is_open=0 AND o.id<>jobs.id AND lower(o.title)=lower(jobs.title) AND o.first_seen<jobs.first_seen) AS reposted FROM jobs WHERE ";

    synchronized List<Map<String, Object>> jobs(String view, String q) throws SQLException, IOException {
        String where = switch (view) {
            case "matches" -> "status='new' AND is_open=1";
            case "skipped" -> "status='skipped' AND is_open=1";
            default -> "status NOT IN ('new','skipped')";
        };
        String order = view.equals("tracker") ? "COALESCE(applied_on, substr(first_seen,1,10)) DESC, id DESC" : "score DESC, posted DESC, id DESC";
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        var out = rows(LIST + where + " AND (company LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\' OR location LIKE ? ESCAPE '\\') ORDER BY " + order + " LIMIT 300", like, like, like);
        fits(out);
        if (!view.equals("tracker")) explain(out, false);
        return out;
    }

    private void fits(List<Map<String, Object>> jobs) throws SQLException, IOException {
        double mine = settings().myYears();
        for (var j : jobs) j.put("fit", Matcher.fit((String) j.get("title"), (Integer) j.get("min_years"), mine));
    }

    // ---- Applying ----

    /** Job boards whose forms jobHunt can fill in. */
    static final Set<String> CAN_FILL = Set.of("greenhouse");

    synchronized List<Map<String, Object>> toApply() throws SQLException {
        return rows("SELECT id, source, board, ext_id, company, title, min_years FROM jobs WHERE status IN ('saved','draft') AND source<>'manual' AND is_open=1 ORDER BY source<>'greenhouse', score DESC, id DESC");
    }

    synchronized int sentToday() throws SQLException { return count("SELECT COUNT(*) AS n FROM sent WHERE at > ?", LocalDate.now().atStartOfDay().toString()); }

    /** The day the person applied to the same company and title, or null. */
    synchronized String appliedBefore(String company, String title) throws SQLException {
        for (var r : rows("SELECT company, title, applied_on FROM jobs WHERE applied_on IS NOT NULL"))
            if (Matcher.key((String) r.get("company"), (String) r.get("title")).equals(Matcher.key(company, title))) return (String) r.get("applied_on");
        return null;
    }

    private void move(long id, String status, String on) throws SQLException {
        run("UPDATE jobs SET status=?, reason='', applied_on=COALESCE(?, applied_on), channel=COALESCE(channel, ?) WHERE id=?", status, on, on == null ? null : "company", id);
        run("INSERT INTO events VALUES(?,?,?,?)", id, now(), status, on == null ? "" : "Sent by jobHunt");
    }

    /** Puts a job under To apply, unless it is further along already. */
    synchronized void keep(long id) throws SQLException {
        atomically(() -> { if (!rows("SELECT 1 AS x FROM jobs WHERE id=? AND status IN ('new','skipped','ignored')", id).isEmpty()) move(id, "saved", null); return null; });
    }

    synchronized void draft(long id) throws SQLException {
        atomically(() -> { if (rows("SELECT 1 AS x FROM jobs WHERE id=? AND (status='draft' OR applied_on IS NOT NULL)", id).isEmpty()) move(id, "draft", null); return null; });
    }

    synchronized void closed(long id) throws SQLException { run("UPDATE jobs SET is_open=0 WHERE id=?", id); }

    synchronized void sent(long id, Map<String, String> answers) throws SQLException {
        atomically(() -> {
            try { run("INSERT INTO sent VALUES(?,?,?) ON CONFLICT(job_id) DO UPDATE SET at=excluded.at, answers=excluded.answers", id, now(), JSON.writeValueAsString(answers)); }
            catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
            move(id, "applied", LocalDate.now().toString());
            return null;
        });
        try { rejudge(settings()); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    synchronized List<Map<String, Object>> answers() throws SQLException { return rows("SELECT id, q, a, used, key FROM answers ORDER BY used DESC, id"); }

    synchronized Map<String, Object> answer(String question) throws SQLException {
        var r = rows("SELECT id, a, used FROM answers WHERE key=?", Form.key(question));
        return r.isEmpty() ? null : r.getFirst();
    }

    synchronized void usedAnswer(String question) throws SQLException { run("UPDATE answers SET used=used+1 WHERE key=?", Form.key(question)); }

    synchronized void saveAnswer(String question, String answer) throws SQLException {
        String q = question == null ? "" : question.strip(), a = answer == null ? "" : answer.strip();
        if (q.isEmpty() || q.length() > 1000) throw new IllegalArgumentException("Write the question first.");
        if (a.isEmpty() || a.length() > 5000) throw new IllegalArgumentException("Write an answer first.");
        run("INSERT INTO answers(key,q,a,used) VALUES(?,?,?,0) ON CONFLICT(key) DO UPDATE SET a=excluded.a", Form.key(q), q, a);
    }

    synchronized void removeAnswer(long id) throws SQLException { run("DELETE FROM answers WHERE id=?", id); }

    /** The person's own preparation for one interview: their examples, and what they have ticked off. */
    synchronized void prepare(long id, String json) throws SQLException {
        if (json.length() > 50_000) throw new IllegalArgumentException("That is too long to keep.");
        put("prepare:" + id, json);
    }

    // ---- What a job asks for ----

    private final Map<Long, List<String>> asked = new java.util.HashMap<>();

    /** Adds the skills, pay and warnings a person would look for, all read from the listing itself. */
    private void explain(List<Map<String, Object>> jobs, boolean full) throws SQLException, IOException {
        var p = profile();
        var mine = p == null ? List.<String>of() : p.skills();
        var s = settings();
        for (var j : jobs) {
            long id = ((Number) j.get("id")).longValue();
            String text = j.get("description") instanceof String d ? d : (String) rows("SELECT description FROM jobs WHERE id=?", id).getFirst().get("description");
            text = text == null ? "" : text;
            String t = text;
            var want = asked.computeIfAbsent(id, x -> Resume.named(t));
            var have = want.stream().filter(k -> mine.stream().anyMatch(m -> m.equalsIgnoreCase(k))).toList();
            j.put("asked", want.size()); j.put("have", have.size());
            if (full) { j.put("haveSkills", have); j.put("lackSkills", want.stream().filter(k -> !have.contains(k)).toList()); }
            j.put("pay", Matcher.pay(text));
            if (s.warn()) j.put("warning", Matcher.warning(text));
            var c = Companies.of((String) j.get("company"));
            if (c != null) { j.put("type", c.type()); j.put("field", c.field()); }
            j.put("wanted", Companies.wanted((String) j.get("company"), s));
        }
    }

    synchronized Map<String, Object> job(long id) throws SQLException, IOException {
        var r = rows("SELECT * FROM jobs WHERE id=?", id);
        if (r.isEmpty()) return null;
        fits(r);
        explain(r, true);
        var j = r.getFirst();
        var was = rows("SELECT at, answers FROM sent WHERE job_id=?", id);
        if (!was.isEmpty()) { j.put("sentAt", was.getFirst().get("at")); j.put("sentAnswers", JSON.readTree((String) was.getFirst().get("answers"))); }
        String ready = get("prepare:" + id);
        if (ready != null) j.put("prepare", JSON.readTree(ready));
        j.put("openJobs", count("SELECT COUNT(*) AS n FROM jobs WHERE source=? AND board=? AND is_open=1", j.get("source"), j.get("board")));
        j.put("canFill", CAN_FILL.contains(j.get("source")));
        String word = firstWord((String) j.get("company"));
        j.put("tasks", tasks().stream().filter(t -> t.get("done") == null && (id == (t.get("job_id") instanceof Number n ? n.longValue() : -1) || (t.get("who") instanceof String w && !word.isEmpty() && firstWord(w).equals(word)))).toList());
        j.put("history", rows("SELECT at, status, note FROM events WHERE job_id=? ORDER BY at DESC, rowid DESC", id));
        return r.getFirst();
    }

    synchronized void mark(long id, String status, String notes, String channel, boolean force) throws SQLException, IOException {
        checkStatus(status);
        var job = job(id);
        if (job == null) throw new IllegalArgumentException("That job is no longer in the tracker.");
        boolean sent = !NOT_SENT.contains(status);
        String appliedOn = (String) job.get("applied_on");
        if (sent && appliedOn == null && !force) warnIfApplied((String) job.get("company"), (String) job.get("title"));
        if (sent && appliedOn == null) appliedOn = LocalDate.now().toString();
        if (!sent && !status.equals("ignored")) appliedOn = null;
        String on = appliedOn;
        Settings s = settings();
        atomically(() -> {
            run("UPDATE jobs SET status=?, reason='', applied_on=?, notes=COALESCE(?, notes), channel=COALESCE(?, channel, ?) WHERE id=?", status, on, notes, channel(channel), sent ? "company" : null, id);
            if (!status.equals(job.get("status"))) run("INSERT INTO events VALUES(?,?,?,?)", id, now(), status, "");
            rejudge(s);
            return null;
        });
    }

    /** Adds an application made elsewhere, such as on LinkedIn. */
    synchronized long add(Map<String, String> f, boolean force) throws SQLException, IOException {
        Settings s = settings();
        return atomically(() -> { long id = insertManual(f, force, ""); rejudge(s); return id; });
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
            if (!force) warnIfApplied(company, title);
        }
        run("INSERT INTO jobs(source,board,ext_id,company,title,location,url,description,posted,score,status,applied_on,notes,first_seen,channel) VALUES('manual','',?,?,?,?,?,'','',0,?,?,?,?,?)",
                java.util.UUID.randomUUID().toString(), company, title, f.getOrDefault("location", ""), url, status, on, f.getOrDefault("notes", ""), now(), channel(f.get("channel")));
        long id = ((Number) rows("SELECT last_insert_rowid() AS id").getFirst().get("id")).longValue();
        // An application added late belongs to the day it was made, not to today.
        run("INSERT INTO events VALUES(?,?,?,?)", id, on == null || on.equals(LocalDate.now().toString()) ? now() : on + "T12:00:00", status, note);
        return id;
    }

    /** CSV with the columns company, title, and optionally applied_on, status, url, location, notes. */
    synchronized Map<String, Object> importCsv(String csv) throws SQLException, IOException {
        var table = Csv.parse(csv);
        if (table.isEmpty()) throw new IllegalArgumentException("That file is empty.");
        var head = table.getFirst().stream().map(h -> h.strip().toLowerCase()).toList();
        if (!head.contains("company") || !head.contains("title")) throw new IllegalArgumentException("The first line must name the columns company and title.");
        Settings s = settings();
        return atomically(() -> {
            var seen = new HashSet<String>();
            for (var r : rows("SELECT company, title FROM jobs WHERE status NOT IN ('new','skipped')")) seen.add(Matcher.key((String) r.get("company"), (String) r.get("title")));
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
            rejudge(s);
            return Map.of("added", added, "already", already, "problems", problems);
        });
    }

    /** The same columns that importCsv reads. */
    synchronized String exportCsv() throws SQLException {
        var b = new StringBuilder(Csv.line("company", "title", "applied_on", "status", "channel", "location", "url", "notes"));
        for (var r : rows("SELECT * FROM jobs WHERE status NOT IN ('new','skipped') ORDER BY applied_on DESC, id DESC"))
            b.append(Csv.line(r.get("company"), r.get("title"), r.get("applied_on"), r.get("status"), r.get("channel"), r.get("location"), r.get("url"), r.get("notes")));
        return b.toString();
    }

    /** One copy a day, keeping the newest seven. */
    synchronized void backup(Path dir) throws SQLException, IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("jobhunt-" + LocalDate.now() + ".db");
        if (Files.exists(file)) return;
        run("VACUUM INTO ?", file.toString());
        try (var list = Files.list(dir)) {
            for (Path old : list.filter(p -> p.getFileName().toString().startsWith("jobhunt-")).sorted(java.util.Comparator.reverseOrder()).skip(7).toList()) Files.delete(old);
        }
    }

    synchronized Profile profile() throws SQLException, IOException {
        String s = get("profile");
        return s == null ? null : JSON.readValue(s, Profile.class);
    }

    synchronized void saveProfile(Profile p) throws SQLException, IOException { put("profile", JSON.writeValueAsString(p.checked())); }

    synchronized boolean needsSetup() throws SQLException {
        return get("settings") == null;
    }

    synchronized Map<String, Object> counts() throws SQLException {
        var by = new LinkedHashMap<String, Object>();
        for (var r : rows("SELECT status, COUNT(*) AS n FROM jobs WHERE status NOT IN ('new','skipped') OR is_open=1 GROUP BY status")) by.put((String) r.get("status"), r.get("n"));
        var out = new LinkedHashMap<String, Object>();
        out.put("status", by);
        out.put("boards", rows("SELECT COUNT(*) AS n FROM boards").getFirst().get("n"));
        out.put("appliedWeek", rows("SELECT COUNT(*) AS n FROM jobs WHERE applied_on >= ?", LocalDate.now().minusDays(6).toString()).getFirst().get("n"));
        out.put("tasks", rows("SELECT COUNT(*) AS n FROM tasks WHERE done IS NULL").getFirst().get("n"));
        out.put("inbox", inbox().stream().filter(m -> !"linkedin".equals(m.get("kind")) && !"check".equals(m.get("kind")) && !Boolean.TRUE.equals(m.get("tracked"))).count());
        out.put("answers", count("SELECT COUNT(*) AS n FROM answers"));
        out.put("appliedToday", count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on = ?", LocalDate.now().toString()));
        out.put("skipReasons", rows("SELECT reason, COUNT(*) AS n FROM jobs WHERE status='skipped' AND is_open=1 GROUP BY reason ORDER BY n DESC LIMIT 12"));
        return out;
    }

    static final List<String> CHANNELS = List.of("company", "linkedin", "naukri", "email", "referral", "other");

    private static String channel(String c) {
        if (c == null || c.isBlank()) return null;
        if (!CHANNELS.contains(c.strip().toLowerCase())) throw new IllegalArgumentException("Unknown channel \"" + c + "\". Use one of: " + String.join(", ", CHANNELS) + ".");
        return c.strip().toLowerCase();
    }

    // ---- Mail ----

    synchronized boolean mailSeen(String key) throws SQLException { return !rows("SELECT 1 AS x FROM mail WHERE key=?", key).isEmpty(); }

    synchronized void saveMail(String key, LocalDateTime at, String addr, String subject, MailRules.Found f) throws SQLException {
        atomically(() -> {
            if (run("INSERT OR IGNORE INTO mail(key,at,addr,subject,kind,who,title,channel,reply,n,due) VALUES(?,?,?,?,?,?,?,?,?,?,?)", key, at.toString(), addr, subject, f.kind(), f.who(), f.title(),
                    f.channel(), f.reply() ? 1 : 0, f.count(), f.due() == null ? null : f.due().toString()) == 0) return null;
            String what = switch (f.kind()) {
                case "assessment" -> "Take the assessment: ";
                case "interview" -> "Answer the interview invite: ";
                case "unfinished" -> "Finish the application: ";
                case "offer" -> "Answer the offer: ";
                default -> null;
            };
            if (what == null) return null;
            long mail = ((Number) rows("SELECT id FROM mail WHERE key=?", key).getFirst().get("id")).longValue();
            String due = f.due() == null ? null : f.due().toString();
            // A second reminder about the same thing updates the first task.
            var same = rows("SELECT id FROM tasks WHERE done IS NULL AND kind=? AND who=?", f.kind(), f.who());
            if (!same.isEmpty()) run("UPDATE tasks SET told=CASE WHEN ? IS NULL OR ? IS due THEN told ELSE 0 END, due=COALESCE(?, due), mail_id=? WHERE id=?", due, due, due, mail, same.getFirst().get("id"));
            else run("INSERT INTO tasks(title,kind,due,who,mail_id,created,told) VALUES(?,?,?,?,?,?,?)", what + f.who(), f.kind(), due, f.who(), mail, now(), f.due() != null && f.due().isBefore(LocalDateTime.now()) ? 3 : 0);
            return null;
        });
    }

    private static String firstWord(String company) { return Matcher.norm(company).split(" ")[0]; }

    /** Unhandled job mail, each with the tracked application it seems to be about and the status it suggests. */
    synchronized List<Map<String, Object>> inbox() throws SQLException {
        var sent = rows("SELECT id, company, title, status, applied_on FROM jobs WHERE applied_on IS NOT NULL ORDER BY applied_on DESC");
        var out = rows("SELECT * FROM mail WHERE handled=0 ORDER BY at DESC LIMIT 300");
        for (var m : out) {
            String kind = (String) m.get("kind"), who = (String) m.get("who"), dom = ((String) m.get("addr")).replaceAll(".*@", "");
            var hits = sent.stream().filter(j -> { String w = firstWord((String) j.get("company")); return !w.isEmpty() && (w.equals(firstWord(who)) || (w.length() > 3 && dom.contains(w))); }).toList();
            if (kind.equals("applied")) {
                LocalDate day = LocalDate.parse(((String) m.get("at")).substring(0, 10));
                m.put("tracked", hits.stream().anyMatch(j -> Math.abs(ChronoUnit.DAYS.between(day, LocalDate.parse((String) j.get("applied_on")))) <= 7));
            } else if (hits.size() == 1 && List.of("rejected", "assessment", "interview", "offer").contains(kind)) {
                if (kind.equals(hits.getFirst().get("status"))) m.put("tracked", true);
                else m.put("job", hits.getFirst());
            }
        }
        return out;
    }

    /** accept: update or add the application this mail is about. dismiss: just clear it. */
    synchronized void handleMail(long id, String action, String title) throws SQLException, IOException {
        var m = inbox().stream().filter(x -> ((Number) x.get("id")).longValue() == id).findFirst().orElseThrow(() -> new IllegalArgumentException("That email has already been dealt with."));
        if (action.equals("accept")) {
            if (m.get("job") instanceof Map<?, ?> j) mark(((Number) j.get("id")).longValue(), (String) m.get("kind"), null, null, true);
            else if (m.get("kind").equals("applied") && !"naukri".equals(m.get("channel"))) addFromMail(m, title);
            else throw new IllegalArgumentException("There is no matching application to update.");
        } else if (!action.equals("dismiss")) throw new IllegalArgumentException("Unknown action.");
        run("UPDATE mail SET handled=1 WHERE id=?", id);
    }

    synchronized int addAllFromMail() throws SQLException, IOException {
        int n = 0;
        // Emails that name the job come first, so the application gets a proper title.
        for (var first : inbox().stream().sorted(java.util.Comparator.comparing(x -> String.valueOf(x.get("title")).isBlank())).toList()) {
            // Look again each time: a LinkedIn email and a company email are often about one application.
            var m = inbox().stream().filter(x -> x.get("id").equals(first.get("id"))).findFirst().orElse(null);
            if (m == null || !m.get("kind").equals("applied") || "naukri".equals(m.get("channel"))) continue;
            if (!Boolean.TRUE.equals(m.get("tracked"))) { addFromMail(m, null); n++; }
            run("UPDATE mail SET handled=1 WHERE id=?", m.get("id"));
        }
        return n;
    }

    private void addFromMail(Map<String, Object> m, String title) throws SQLException, IOException {
        String t = title != null && !title.isBlank() ? title : (String) m.get("title");
        add(Map.of("company", (String) m.get("who"), "title", t == null || t.isBlank() ? "Role not given" : t, "status", "applied", "applied_on", ((String) m.get("at")).substring(0, 10), "channel", (String) m.get("channel")), true);
    }

    // ---- Reminders ----

    synchronized List<Map<String, Object>> tasks() throws SQLException {
        return rows("SELECT t.*, m.subject, m.addr, m.at AS mail_at FROM tasks t LEFT JOIN mail m ON m.id=t.mail_id WHERE t.done IS NULL OR t.done >= ? ORDER BY t.done IS NOT NULL, t.due IS NULL, t.due, t.id", LocalDateTime.now().minusDays(7).toString());
    }

    synchronized void addTask(String title, String kind, String due, Long job) throws SQLException {
        if (title == null || title.isBlank() || title.length() > 200) throw new IllegalArgumentException("Say what you need to do, in 200 characters or fewer.");
        if (!List.of("promise", "followup", "interview", "assessment", "other").contains(kind)) throw new IllegalArgumentException("Choose what kind of reminder this is.");
        run("INSERT INTO tasks(title,kind,due,job_id,created) VALUES(?,?,?,?,?)", title.strip(), kind, due(due), job, now());
    }

    private static String due(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDateTime.parse(s).withSecond(0).withNano(0).toString(); }
        catch (DateTimeParseException e) { throw new IllegalArgumentException("Choose a date and time."); }
    }

    synchronized void changeTask(long id, Boolean done, boolean setDue, String due) throws SQLException {
        if (done != null) run("UPDATE tasks SET done=? WHERE id=?", done ? now() : null, id);
        if (setDue) run("UPDATE tasks SET due=?, told=0 WHERE id=?", due(due), id);
    }

    synchronized void removeTask(long id) throws SQLException { run("DELETE FROM tasks WHERE id=?", id); }

    /** Tasks that have just come within a day, within three hours, or past due. Each stage is told once. */
    synchronized List<Map<String, String>> dueReminders() throws SQLException {
        var out = new ArrayList<Map<String, String>>();
        LocalDateTime now = LocalDateTime.now();
        for (var t : rows("SELECT id, title, due, told FROM tasks WHERE done IS NULL AND due IS NOT NULL AND told < 3")) {
            long minutes = ChronoUnit.MINUTES.between(now, LocalDateTime.parse((String) t.get("due")));
            int stage = minutes <= 0 ? 3 : minutes <= 180 ? 2 : minutes <= 1440 ? 1 : 0;
            if (stage <= ((Number) t.get("told")).intValue()) continue;
            run("UPDATE tasks SET told=? WHERE id=?", stage, t.get("id"));
            out.add(Map.of("heading", stage == 3 ? "Past due" : minutes < 90 ? "Due in " + minutes + " minutes" : "Due in " + Math.round(minutes / 60.0) + " hours", "title", (String) t.get("title")));
        }
        return out;
    }

    // ---- Report and insights ----

    record Report(String shortText, String text) {}

    private int count(String sql, Object... args) throws SQLException { return ((Number) rows(sql, args).getFirst().get("n")).intValue(); }

    synchronized Map<String, Object> activity(String since) throws SQLException {
        var m = new LinkedHashMap<String, Object>();
        m.put("applied", count("SELECT COUNT(DISTINCT job_id) AS n FROM events WHERE status='applied' AND COALESCE(note,'')<>'Imported' AND at > ?", since));
        m.put("linkedin", count("SELECT COUNT(DISTINCT who) AS n FROM mail WHERE kind='linkedin' AND at > ?", since));
        m.put("replies", count("SELECT COUNT(*) AS n FROM mail WHERE reply=1 AND at > ?", since));
        m.put("assessments", count("SELECT COUNT(*) AS n FROM mail WHERE kind='assessment' AND at > ?", since));
        m.put("interviews", count("SELECT COUNT(*) AS n FROM mail WHERE kind='interview' AND at > ?", since));
        m.put("rejections", count("SELECT COUNT(*) AS n FROM mail WHERE kind='rejected' AND at > ?", since));
        m.put("matches", count("SELECT COUNT(*) AS n FROM jobs WHERE status='new' AND is_open=1 AND first_seen > ?", since));
        return m;
    }

    synchronized Report report(String since) throws SQLException {
        var a = activity(since);
        String line = a.get("applied") + " applied, " + a.get("linkedin") + " LinkedIn, " + a.get("replies") + " replies, " + a.get("assessments") + " assessments, " + a.get("interviews") + " interviews";
        var b = new StringBuilder("Since " + since.replace('T', ' ').substring(0, 16) + "\n\n");
        b.append("Jobs applied: ").append(a.get("applied")).append("\nPeople who messaged on LinkedIn: ").append(a.get("linkedin")).append("\nEmail replies: ").append(a.get("replies"))
                .append("\nAssessment invites: ").append(a.get("assessments")).append("\nInterview invites: ").append(a.get("interviews")).append("\nRejections: ").append(a.get("rejections")).append("\nNew job matches: ").append(a.get("matches")).append('\n');
        var due = rows("SELECT title, due FROM tasks WHERE done IS NULL AND due IS NOT NULL ORDER BY due LIMIT 10");
        if (!due.isEmpty()) b.append("\nComing up\n");
        for (var t : due) b.append("- ").append(((String) t.get("due")).replace('T', ' ')).append("  ").append(t.get("title")).append('\n');
        var news = rows("SELECT kind, who, subject FROM mail WHERE kind IN ('offer','interview','assessment','rejected','reply') AND at > ? ORDER BY at DESC LIMIT 30", since);
        if (!news.isEmpty()) b.append("\nEmails\n");
        for (var n : news) b.append("- ").append(n.get("kind")).append(": ").append(n.get("who")).append(" - ").append(n.get("subject")).append('\n');
        return new Report(line, b.toString());
    }

    synchronized Map<String, Object> insights() throws SQLException {
        var out = new LinkedHashMap<String, Object>();
        // Uses the history, because a job now marked Rejected may have reached an interview first.
        out.put("channels", rows("""
                SELECT COALESCE(channel,'other') AS channel, COUNT(*) AS sent,
                  SUM(EXISTS(SELECT 1 FROM events e WHERE e.job_id=jobs.id AND e.status IN ('assessment','interview','offer','rejected'))) AS answered,
                  SUM(EXISTS(SELECT 1 FROM events e WHERE e.job_id=jobs.id AND e.status IN ('assessment','interview','offer'))) AS positive
                FROM jobs WHERE applied_on IS NOT NULL GROUP BY 1 ORDER BY sent DESC"""));
        var weeks = new ArrayList<Map<String, Object>>();
        LocalDate monday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        for (int i = 7; i >= 0; i--) {
            LocalDate from = monday.minusWeeks(i);
            weeks.add(Map.of("week", from.toString(), "n", count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on >= ? AND applied_on < ?", from.toString(), from.plusWeeks(1).toString())));
        }
        out.put("weeks", weeks);
        var far = new LinkedHashMap<String, Object>();
        far.put("Applied", count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on IS NOT NULL"));
        for (String[] f : new String[][] {{"Got a reply", "'assessment','interview','offer','rejected'"}, {"Assessment", "'assessment'"}, {"Interview", "'interview'"}, {"Offer", "'offer'"}})
            far.put(f[0], count("SELECT COUNT(DISTINCT e.job_id) AS n FROM events e JOIN jobs j ON j.id=e.job_id WHERE j.applied_on IS NOT NULL AND e.status IN (" + f[1] + ")"));
        out.put("far", far);
        out.put("silent", rows("SELECT id, company, title, applied_on, channel FROM jobs WHERE status='applied' AND applied_on <= ? AND NOT EXISTS(SELECT 1 FROM tasks t WHERE t.job_id=jobs.id AND t.kind='followup') ORDER BY applied_on DESC LIMIT 50", LocalDate.now().minusDays(14).toString()));
        return out;
    }

    private void warnIfApplied(String company, String title) throws SQLException {
        String on = appliedBefore(company, title);
        if (on != null) throw new Duplicate("You already applied to " + title + " at " + company + " on " + on + ".");
    }

    private static void checkStatus(String status) {
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("Unknown status \"" + status + "\". Use one of: " + String.join(", ", STATUSES.subList(1, STATUSES.size())) + ".");
    }

    static String now() { return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(); }

    @Override public synchronized void close() throws SQLException { db.close(); }
}
