package app.jobhunt.profile;

import app.jobhunt.applying.forms.Question;
import app.jobhunt.database.Database;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/** Answers the person has given to forms, kept so that they are asked only once. */
public final class Answers {
    private final Database db;

    public Answers(Database db) { this.db = db; }

    public List<Map<String, Object>> all() throws SQLException { synchronized (db) { return db.rows("SELECT id, q, a, used, key FROM answers ORDER BY used DESC, id"); } }

    public Map<String, Object> find(String question) throws SQLException {
        synchronized (db) {
            var r = db.rows("SELECT id, a, used FROM answers WHERE key=?", Question.key(question));
            return r.isEmpty() ? null : r.getFirst();
        }
    }

    public void used(String question) throws SQLException { synchronized (db) { db.run("UPDATE answers SET used=used+1 WHERE key=?", Question.key(question)); } }

    public void save(String question, String answer) throws SQLException {
        synchronized (db) {
            String q = question == null ? "" : question.strip(), a = answer == null ? "" : answer.strip();
            if (q.isEmpty() || q.length() > 1000) throw new IllegalArgumentException("Write the question first.");
            if (a.isEmpty() || a.length() > 5000) throw new IllegalArgumentException("Write an answer first.");
            db.run("INSERT INTO answers(key,q,a,used) VALUES(?,?,?,0) ON CONFLICT(key) DO UPDATE SET a=excluded.a", Question.key(q), q, a);
        }
    }

    public void remove(long id) throws SQLException { synchronized (db) { db.run("DELETE FROM answers WHERE id=?", id); } }

    public int count() throws SQLException { return db.count("SELECT COUNT(*) AS n FROM answers"); }
}
