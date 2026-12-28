package app.jobhunt.notification;

import app.jobhunt.database.Database;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Things to do, with their deadlines. Tells the person as each one comes close. */
public final class Reminders {
    private final Database db;

    public Reminders(Database db) { this.db = db; }

    public List<Map<String, Object>> all() throws SQLException {
        synchronized (db) {
            return db.rows("SELECT t.*, m.subject, m.addr, m.at AS mail_at FROM tasks t LEFT JOIN mail m ON m.id=t.mail_id WHERE t.done IS NULL OR t.done >= ? ORDER BY t.done IS NOT NULL, t.due IS NULL, t.due, t.id", LocalDateTime.now().minusDays(7).toString());
        }
    }

    public void add(String title, String kind, String due, Long job) throws SQLException {
        synchronized (db) {
            if (title == null || title.isBlank() || title.length() > 200) throw new IllegalArgumentException("Say what you need to do, in 200 characters or fewer.");
            if (!List.of("promise", "followup", "interview", "assessment", "other").contains(kind)) throw new IllegalArgumentException("Choose what kind of reminder this is.");
            db.run("INSERT INTO tasks(title,kind,due,job_id,created) VALUES(?,?,?,?,?)", title.strip(), kind, due(due), job, Database.now());
        }
    }

    private static String due(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDateTime.parse(s).withSecond(0).withNano(0).toString(); }
        catch (DateTimeParseException e) { throw new IllegalArgumentException("Choose a date and time."); }
    }

    public void change(long id, Boolean done, boolean setDue, String due) throws SQLException {
        synchronized (db) {
            if (done != null) db.run("UPDATE tasks SET done=? WHERE id=?", done ? Database.now() : null, id);
            if (setDue) db.run("UPDATE tasks SET due=?, told=0 WHERE id=?", due(due), id);
        }
    }

    public void remove(long id) throws SQLException { synchronized (db) { db.run("DELETE FROM tasks WHERE id=?", id); } }

    /** Tasks that have just come within a day, within three hours, or past due. Each stage is told once. */
    public List<Map<String, String>> nowDue() throws SQLException {
        synchronized (db) {
            var out = new ArrayList<Map<String, String>>();
            LocalDateTime now = LocalDateTime.now();
            for (var t : db.rows("SELECT id, title, due, told FROM tasks WHERE done IS NULL AND due IS NOT NULL AND told < 3")) {
                long minutes = ChronoUnit.MINUTES.between(now, LocalDateTime.parse((String) t.get("due")));
                int stage = minutes <= 0 ? 3 : minutes <= 180 ? 2 : minutes <= 1440 ? 1 : 0;
                if (stage <= ((Number) t.get("told")).intValue()) continue;
                db.run("UPDATE tasks SET told=? WHERE id=?", stage, t.get("id"));
                out.add(Map.of("heading", stage == 3 ? "Past due" : minutes < 90 ? "Due in " + minutes + " minutes" : "Due in " + Math.round(minutes / 60.0) + " hours", "title", (String) t.get("title")));
            }
            return out;
        }
    }

    public int open() throws SQLException { return db.count("SELECT COUNT(*) AS n FROM tasks WHERE done IS NULL"); }
}
