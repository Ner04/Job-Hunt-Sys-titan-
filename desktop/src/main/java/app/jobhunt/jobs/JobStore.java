package app.jobhunt.jobs;

import app.jobhunt.common.Settings;
import app.jobhunt.common.SettingsStore;
import app.jobhunt.database.Database;
import app.jobhunt.profile.ProfileStore;
import app.jobhunt.profile.Resume;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Jobs found on company boards: which are open, which fit, and why. */
public final class JobStore {
    private final Database db;
    private final SettingsStore settings;
    private final ProfileStore profiles;

    public JobStore(Database db, SettingsStore settings, ProfileStore profiles) { this.db = db; this.settings = settings; this.profiles = profiles; }

    /** Saves new choices and judges every undecided job again, both or neither. */
    public void changeRules(Settings s) throws SQLException, IOException {
        s.check();
        synchronized (db) {
            db.atomically(() -> {
                try { settings.save(s); } catch (IOException e) { throw new IllegalStateException(e); }
                rejudge(s);
                return null;
            });
        }
    }

    private Set<String> applied() throws SQLException {
        var keys = new HashSet<String>();
        for (var r : db.rows("SELECT company, title FROM jobs WHERE applied_on IS NOT NULL")) keys.add(Matcher.key((String) r.get("company"), (String) r.get("title")));
        return keys;
    }

    /** Applies the current rules to jobs the person has not acted on, without downloading anything. */
    public void rejudge(Settings s) throws SQLException {
        var applied = applied();
        try (var up = db.prepare("UPDATE jobs SET status=?, reason=?, min_years=?, score=? WHERE id=?")) {
            for (var r : db.rows("SELECT * FROM jobs WHERE status IN ('new','skipped') AND source<>'manual'")) {
                var v = Matcher.judge(new Job("", "", "", (String) r.get("company"), (String) r.get("title"), (String) r.get("location"), "",
                        (String) r.get("description"), ""), s, applied);
                up.setString(1, v.status()); up.setString(2, v.reason()); up.setObject(3, v.minYears()); up.setInt(4, v.score()); up.setObject(5, r.get("id"));
                up.addBatch();
            }
            up.executeBatch();
        }
    }

    /** Saves one board's current list and returns how many new matches it brought. */
    public int saveBoard(String source, String board, List<Job> jobs, Settings s) throws SQLException {
        synchronized (db) {
            return db.atomically(() -> {
                var applied = applied();
                var known = new LinkedHashMap<String, Map<String, Object>>();
                for (var r : db.rows("SELECT id, ext_id, status FROM jobs WHERE source=? AND board=?", source, board)) known.put((String) r.get("ext_id"), r);
                db.run("UPDATE jobs SET is_open=0 WHERE source=? AND board=?", source, board);
                int fresh = 0;
                for (Job j : jobs) {
                    var old = known.get(j.extId());
                    if (old != null && !Set.of("new", "skipped").contains(old.get("status"))) {
                        db.run("UPDATE jobs SET is_open=1 WHERE id=?", old.get("id"));
                        continue;
                    }
                    var v = Matcher.judge(j, s, applied);
                    db.run("""
                            INSERT INTO jobs(source,board,ext_id,company,title,location,url,description,posted,min_years,score,status,reason,first_seen)
                            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                            ON CONFLICT(source,board,ext_id) DO UPDATE SET title=excluded.title, location=excluded.location, url=excluded.url,
                              description=excluded.description, min_years=excluded.min_years, score=excluded.score, status=excluded.status,
                              reason=excluded.reason, is_open=1""",
                            source, board, j.extId(), j.company(), j.title(), j.location(), j.url(), j.description(), j.posted(),
                            v.minYears(), v.score(), v.status(), v.reason(), Database.now());
                    if (old == null && v.status().equals("new")) fresh++;
                }
                db.run("UPDATE boards SET jobs=?, error=NULL WHERE source=? AND board=?", jobs.size(), source, board);
                return fresh;
            });
        }
    }

    public void boardFailed(String source, String board, String error) throws SQLException {
        synchronized (db) {
            db.run("UPDATE boards SET error=? WHERE source=? AND board=?", error, source, board);
        }
    }

    public void addBoard(String source, String board, int jobs) throws SQLException {
        synchronized (db) {
            db.run("INSERT OR IGNORE INTO boards(source,board,jobs) VALUES(?,?,?)", source, board, jobs);
        }
    }

    public void removeBoard(String source, String board) throws SQLException {
        synchronized (db) {
            db.atomically(() -> {
                db.run("DELETE FROM boards WHERE source=? AND board=?", source, board);
                // Anything the person acted on stays in the tracker.
                return db.run("DELETE FROM jobs WHERE source=? AND board=? AND status IN ('new','skipped')", source, board);
            });
        }
    }

    public List<Map<String, Object>> boards() throws SQLException {
        synchronized (db) {
            return db.rows("""
                    SELECT b.source, b.board, b.jobs, b.error, (SELECT company FROM jobs j WHERE j.source=b.source AND j.board=b.board LIMIT 1) AS name,
                      (SELECT COUNT(*) FROM jobs j WHERE j.source=b.source AND j.board=b.board AND j.status='new' AND j.is_open=1) AS matches
                    FROM boards b ORDER BY matches DESC, b.board""");
        }
    }

    private static final String LIST = "SELECT id, source, company, title, location, url, posted, min_years, score, status, reason, is_open, first_seen, applied_on, notes, channel, "
            + "EXISTS(SELECT 1 FROM jobs o WHERE o.source=jobs.source AND o.board=jobs.board AND o.source<>'manual' AND o.is_open=0 AND o.id<>jobs.id AND lower(o.title)=lower(jobs.title) AND o.first_seen<jobs.first_seen) AS reposted FROM jobs WHERE ";

    public List<Map<String, Object>> list(String view, String q) throws SQLException, IOException {
        synchronized (db) {
            String where = switch (view) {
                case "matches" -> "status='new' AND is_open=1";
                case "skipped" -> "status='skipped' AND is_open=1";
                default -> "status NOT IN ('new','skipped')";
            };
            String order = view.equals("tracker") ? "COALESCE(applied_on, substr(first_seen,1,10)) DESC, id DESC" : "score DESC, posted DESC, id DESC";
            String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            var out = db.rows(LIST + where + " AND (company LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\' OR location LIKE ? ESCAPE '\\') ORDER BY " + order + " LIMIT 300", like, like, like);
            fits(out);
            if (!view.equals("tracker")) explain(out, false);
            return out;
        }
    }

    public void fits(List<Map<String, Object>> jobs) throws SQLException, IOException {
        double mine = settings.load().myYears();
        for (var j : jobs) j.put("fit", Matcher.fit((String) j.get("title"), (Integer) j.get("min_years"), mine));
    }

    public void closed(long id) throws SQLException { synchronized (db) { db.run("UPDATE jobs SET is_open=0 WHERE id=?", id); } }

    private final Map<Long, List<String>> asked = new java.util.HashMap<>();

    /** Adds the skills, pay and warnings a person would look for, all read from the listing itself. */
    public void explain(List<Map<String, Object>> jobs, boolean full) throws SQLException, IOException {
        var p = profiles.load();
        var mine = p == null ? List.<String>of() : p.skills();
        var s = settings.load();
        for (var j : jobs) {
            long id = ((Number) j.get("id")).longValue();
            String text = j.get("description") instanceof String d ? d : (String) db.rows("SELECT description FROM jobs WHERE id=?", id).getFirst().get("description");
            text = text == null ? "" : text;
            String t = text;
            var want = asked.computeIfAbsent(id, x -> Resume.named(t));
            var have = want.stream().filter(k -> mine.stream().anyMatch(m -> m.equalsIgnoreCase(k))).toList();
            j.put("match", Matcher.percent(have.size(), want.size(), (Integer) j.get("min_years"), s.myYears()));
            j.put("asked", want.size()); j.put("have", have.size());
            if (full) { j.put("haveSkills", have); j.put("lackSkills", want.stream().filter(k -> !have.contains(k)).toList()); }
            j.put("pay", Matcher.pay(text));
            if (s.warn()) j.put("warning", Matcher.warning(text));
            var c = Companies.of((String) j.get("company"));
            if (c != null) { j.put("type", c.type()); j.put("field", c.field()); }
            j.put("wanted", Companies.wanted((String) j.get("company"), s));
        }
    }

    public int boardCount() throws SQLException { return db.count("SELECT COUNT(*) AS n FROM boards"); }
}
