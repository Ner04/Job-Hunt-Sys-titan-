package app.jobhunt.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/** Every table in one place. New tables and columns are added here, in a way that also works on a file made by an older version. */
final class Schema {
    static void prepare(Connection db) throws SQLException {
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
            s.execute("CREATE TABLE IF NOT EXISTS resumes(id INTEGER PRIMARY KEY, name TEXT NOT NULL, file TEXT NOT NULL, words TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS emails(id INTEGER PRIMARY KEY, at TEXT NOT NULL, kind TEXT NOT NULL, addr TEXT NOT NULL, who TEXT NOT NULL, company TEXT NOT NULL, title TEXT NOT NULL, subject TEXT NOT NULL, body TEXT NOT NULL, resume TEXT NOT NULL, job_id INTEGER)");
            s.execute("CREATE TABLE IF NOT EXISTS sent(job_id INTEGER PRIMARY KEY, at TEXT NOT NULL, answers TEXT NOT NULL)");
            try (var r = s.executeQuery("SELECT COUNT(*) FROM pragma_table_info('jobs') WHERE name='channel'")) {
                if (r.next() && r.getInt(1) == 0) try (Statement a = db.createStatement()) { a.execute("ALTER TABLE jobs ADD COLUMN channel TEXT"); }
            }
        }
    }
}
