package app.jobhunt.server.recruiters;

import app.jobhunt.server.account.Keys;
import app.jobhunt.server.common.ApiError;
import app.jobhunt.server.common.Limiter;
import app.jobhunt.server.database.Database;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recruiter contacts, in their own database file. Only the user id connects it to the accounts.
 * Everyone can see which companies are covered; names and emails need the Recruiter plan.
 * Payments are not built: a plan is switched on with the "recruiters plan" command.
 */
public final class Recruiters implements AutoCloseable {
    static final int PER_MONTH = 100, PER_DAY = 20;
    private static final int REPORTS_TO_HIDE = 2;
    private static final long DAY = 24 * 3600;
    private static final List<String> COLUMNS = List.of("name", "company", "title", "email", "location", "source");
    private static final Set<String> PERSONAL = Set.of("gmail.com", "googlemail.com", "yahoo.com", "yahoo.co.in", "yahoo.in", "outlook.com", "hotmail.com", "live.com", "icloud.com", "me.com", "rediffmail.com", "proton.me", "protonmail.com", "aol.com", "zoho.com");
    private static final String VISIBLE = "(SELECT COUNT(*) FROM reports w WHERE w.recruiter_id=r.id) < " + REPORTS_TO_HIDE;
    private final Database db;
    private final Keys keys;
    private final Limiter limit = new Limiter();

    public Recruiters(Path file, Keys keys) throws SQLException {
        this.keys = keys;
        db = new Database(file,
            "CREATE TABLE IF NOT EXISTS recruiters(id INTEGER PRIMARY KEY, name TEXT NOT NULL, company TEXT NOT NULL, title TEXT NOT NULL, email TEXT NOT NULL UNIQUE, location TEXT NOT NULL, source TEXT NOT NULL, updated TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS plans(user_id TEXT PRIMARY KEY, until INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS shown(user_id TEXT NOT NULL, recruiter_id INTEGER NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(user_id, recruiter_id))",
            "CREATE TABLE IF NOT EXISTS reports(user_id TEXT NOT NULL, recruiter_id INTEGER NOT NULL, PRIMARY KEY(user_id, recruiter_id))",
            "CREATE TABLE IF NOT EXISTS interest(user_id TEXT PRIMARY KEY, at INTEGER NOT NULL)",
            // Only a keyed hash, so the list of people who asked to be left out is not itself a list of addresses.
            "CREATE TABLE IF NOT EXISTS removed(email TEXT PRIMARY KEY)");
    }

    private static long now() { return Instant.now().getEpochSecond(); }
    private static long num(Object o) { return ((Number) o).longValue(); }

    // ---------- For members ----------

    private Map<String, Object> plan(String user) throws SQLException {
        var p = db.one("SELECT until FROM plans WHERE user_id=? AND until>?", user, now());
        if (p == null) return null;
        long month = num(db.one("SELECT COUNT(*) AS n FROM shown WHERE user_id=? AND at>?", user, now() - 30 * DAY).get("n"));
        return Map.of("until", Instant.ofEpochSecond(num(p.get("until"))).toString(), "left", Math.max(0, PER_MONTH - month));
    }

    public synchronized Map<String, Object> search(String user, String q) throws SQLException {
        limit.hit("search " + user, 600, 60);
        var where = new StringBuilder(VISIBLE);
        var args = new ArrayList<Object>(List.of(user));
        for (String w : q.strip().split("\\s+")) {
            if (w.isEmpty() || args.size() > 8) continue;
            where.append(" AND (r.company || ' ' || r.title || ' ' || r.location) LIKE ? ESCAPE '\\'");
            args.add("%" + w.replaceAll("([\\\\%_])", "\\\\$1") + "%");
        }
        String from = " FROM recruiters r LEFT JOIN shown s ON s.recruiter_id=r.id AND s.user_id=? WHERE " + where;
        var out = new LinkedHashMap<String, Object>();
        out.put("plan", plan(user));
        out.put("asked", db.one("SELECT 1 AS x FROM interest WHERE user_id=?", user) != null);
        out.put("total", db.one("SELECT COUNT(*) AS n" + from, args.toArray()).get("n"));
        out.put("people", db.all("SELECT r.id, r.company, r.title, r.location, r.updated, CASE WHEN s.at IS NOT NULL THEN r.name END AS name, CASE WHEN s.at IS NOT NULL THEN r.email END AS email"
                + from + " ORDER BY s.at IS NULL, r.company COLLATE NOCASE, r.id LIMIT 50", args.toArray()));
        return out;
    }

    /** Uses one of the month's contacts, unless this one was opened before. */
    public synchronized Map<String, Object> show(String user, long id) throws SQLException {
        if (db.one("SELECT 1 AS x FROM shown WHERE user_id=? AND recruiter_id=?", user, id) == null) {
            var plan = plan(user);
            if (plan == null) throw new ApiError(403, "plan", "Recruiter emails need the Recruiter plan.");
            if (db.one("SELECT 1 AS x FROM recruiters r WHERE id=? AND " + VISIBLE, id) == null) throw new ApiError(404, "gone", "This contact is no longer listed.");
            if (num(plan.get("left")) == 0) throw new ApiError(429, "limit", "You have used this month's " + PER_MONTH + " contacts.");
            if (num(db.one("SELECT COUNT(*) AS n FROM shown WHERE user_id=? AND at>?", user, now() - DAY).get("n")) >= PER_DAY)
                throw new ApiError(429, "limit", "That is " + PER_DAY + " contacts in a day. More than that starts to look like spam, so carry on tomorrow.");
            db.run("INSERT INTO shown VALUES(?,?,?)", user, id, now());
        }
        return Map.of("ok", true);
    }

    public synchronized Map<String, Object> wrong(String user, long id) throws SQLException {
        if (db.one("SELECT 1 AS x FROM shown WHERE user_id=? AND recruiter_id=?", user, id) == null) throw new ApiError(400, "not_shown", "Open the contact first.");
        db.run("INSERT OR IGNORE INTO reports VALUES(?,?)", user, id);
        return Map.of("ok", true);
    }

    public synchronized Map<String, Object> interested(String user) throws SQLException {
        db.run("INSERT OR IGNORE INTO interest VALUES(?,?)", user, now());
        return Map.of("ok", true);
    }

    public synchronized void forget(String user) throws SQLException {
        for (String t : List.of("plans", "shown", "reports", "interest")) db.run("DELETE FROM " + t + " WHERE user_id=?", user);
    }

    // ---------- For the owner, from the command line ----------

    /** Adds or updates contacts. Returns what was wrong with each row that was left out. */
    public synchronized List<String> load(String csv) throws SQLException {
        var rows = parse(csv);
        if (rows.isEmpty()) throw new IllegalArgumentException("The file is empty.");
        var head = rows.getFirst().stream().map(s -> s.strip().toLowerCase()).toList();
        for (String c : COLUMNS) if (!head.contains(c)) throw new IllegalArgumentException("The first line must have these columns: " + String.join(",", COLUMNS));
        var problems = new ArrayList<String>();
        db.run("BEGIN");
        try {
            for (int i = 1; i < rows.size(); i++) {
                var row = rows.get(i);
                if (row.stream().allMatch(String::isBlank)) continue;
                var v = new LinkedHashMap<String, String>();
                for (String c : COLUMNS) { int at = head.indexOf(c); v.put(c, at < row.size() ? row.get(at).replaceAll("\\s+", " ").strip() : ""); }
                String bad = problem(v);
                if (bad != null) { problems.add("Row " + (i + 1) + ": " + bad); continue; }
                String email = v.get("email").toLowerCase();
                // One spelling per company, so that "ACME" and "Acme" do not become two.
                var known = db.one("SELECT company FROM recruiters WHERE company=? COLLATE NOCASE", v.get("company"));
                db.run("INSERT INTO recruiters(name,company,title,email,location,source,updated) VALUES(?,?,?,?,?,?,?) ON CONFLICT(email) DO UPDATE SET name=excluded.name, company=excluded.company, title=excluded.title, location=excluded.location, source=excluded.source, updated=excluded.updated",
                        neat(v.get("name")), known == null ? v.get("company") : known.get("company"), v.get("title").isEmpty() ? "Recruiter" : v.get("title"), email, neat(v.get("location")), v.get("source"), LocalDate.now().toString());
            }
            db.run("COMMIT");
        } catch (SQLException | RuntimeException e) { db.run("ROLLBACK"); throw e; }
        return problems;
    }

    private String problem(Map<String, String> v) throws SQLException {
        String email = v.get("email").toLowerCase(), source = v.get("source");
        for (String c : List.of("name", "company", "email", "source")) if (v.get(c).isEmpty()) return c + " is missing";
        if (v.values().stream().anyMatch(s -> s.length() > 300)) return "a value is too long";
        if (!email.matches("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}")) return "the email is not valid";
        if (PERSONAL.contains(email.substring(email.indexOf('@') + 1))) return "this is a personal address, and only work addresses are kept";
        if (source.toLowerCase().contains("linkedin.com")) return "LinkedIn does not allow collecting contacts from its pages";
        if (!source.matches("(?i)https?://\\S+|permission\\b.+")) return "source must be the public page (https://...) or start with \"permission\", such as \"permission by email 12 Dec 2026\"";
        if (db.one("SELECT 1 AS x FROM removed WHERE email=?", keys.mac(email)) != null) return "this person asked to be left out";
        return null;
    }

    /** Fixes names typed all in capitals or all in small letters; leaves the rest as written. */
    private static String neat(String s) {
        if (!s.equals(s.toUpperCase()) && !s.equals(s.toLowerCase())) return s;
        var m = java.util.regex.Pattern.compile("\\p{L}+").matcher(s);
        return m.replaceAll(r -> r.group().length() < 2 ? r.group().toUpperCase() : r.group().substring(0, 1).toUpperCase() + r.group().substring(1).toLowerCase());
    }

    public synchronized void grant(String user, int days) throws SQLException {
        if (days <= 0) db.run("DELETE FROM plans WHERE user_id=?", user);
        else {
            db.run("INSERT INTO plans VALUES(?,?) ON CONFLICT(user_id) DO UPDATE SET until=excluded.until", user, now() + days * DAY);
            db.run("DELETE FROM interest WHERE user_id=?", user);
        }
    }

    /** Takes a person out for good: a later import cannot bring them back. */
    public synchronized boolean remove(String email) throws SQLException {
        email = email.strip().toLowerCase();
        var r = db.one("SELECT id FROM recruiters WHERE email=?", email);
        db.run("INSERT OR IGNORE INTO removed VALUES(?)", keys.mac(email));
        if (r == null) return false;
        for (String t : List.of("shown", "reports")) db.run("DELETE FROM " + t + " WHERE recruiter_id=?", r.get("id"));
        db.run("DELETE FROM recruiters WHERE id=?", r.get("id"));
        return true;
    }

    public synchronized Map<String, Object> summary() throws SQLException {
        var m = new LinkedHashMap<String, Object>();
        m.put("contacts", db.one("SELECT COUNT(*) AS n FROM recruiters").get("n"));
        m.put("companies", db.one("SELECT COUNT(DISTINCT company) AS n FROM recruiters").get("n"));
        m.put("plans", db.one("SELECT COUNT(*) AS n FROM plans WHERE until>?", now()).get("n"));
        m.put("waiting", db.all("SELECT user_id FROM interest ORDER BY at").stream().map(r -> r.get("user_id")).toList());
        m.put("wrong", db.all("SELECT r.email FROM recruiters r WHERE NOT " + VISIBLE).stream().map(r -> r.get("email")).toList());
        return m;
    }

    private static List<List<String>> parse(String s) {
        var out = new ArrayList<List<String>>();
        var row = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false;
        if (s.startsWith("\uFEFF")) s = s.substring(1);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < s.length() && s.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = false;
            } else if (c == '"' && cell.isEmpty()) quoted = true;
            else if (c == ',' || c == '\n') {
                row.add(cell.toString()); cell.setLength(0);
                if (c == '\n') { out.add(row); row = new ArrayList<>(); }
            } else if (c != '\r') cell.append(c);
        }
        if (!cell.isEmpty() || !row.isEmpty()) { row.add(cell.toString()); out.add(row); }
        return out;
    }

    public synchronized void check() throws SQLException { db.one("SELECT 1 AS x FROM recruiters"); }
    public synchronized void backup(Path dir) throws SQLException, IOException { db.backup(dir); }
    @Override public synchronized void close() throws SQLException { db.close(); }
}
