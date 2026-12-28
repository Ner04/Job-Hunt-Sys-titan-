package app.jobhunt.notification;

import app.jobhunt.database.Database;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Counts what happened, for the Today page and the daily report. */
public final class Reports {
    private final Database db;

    public Reports(Database db) { this.db = db; }

    public record Report(String shortText, String text) {}

    public Map<String, Object> activity(String since) throws SQLException {
        synchronized (db) {
            var m = new LinkedHashMap<String, Object>();
            m.put("applied", db.count("SELECT COUNT(DISTINCT job_id) AS n FROM events WHERE status='applied' AND COALESCE(note,'')<>'Imported' AND at > ?", since));
            m.put("linkedin", db.count("SELECT COUNT(DISTINCT who) AS n FROM mail WHERE kind='linkedin' AND at > ?", since));
            m.put("replies", db.count("SELECT COUNT(*) AS n FROM mail WHERE reply=1 AND at > ?", since));
            m.put("assessments", db.count("SELECT COUNT(*) AS n FROM mail WHERE kind='assessment' AND at > ?", since));
            m.put("interviews", db.count("SELECT COUNT(*) AS n FROM mail WHERE kind='interview' AND at > ?", since));
            m.put("rejections", db.count("SELECT COUNT(*) AS n FROM mail WHERE kind='rejected' AND at > ?", since));
            m.put("matches", db.count("SELECT COUNT(*) AS n FROM jobs WHERE status='new' AND is_open=1 AND first_seen > ?", since));
            return m;
        }
    }

    public Report report(String since) throws SQLException {
        synchronized (db) {
            var a = activity(since);
            String line = a.get("applied") + " applied, " + a.get("linkedin") + " LinkedIn, " + a.get("replies") + " replies, " + a.get("assessments") + " assessments, " + a.get("interviews") + " interviews";
            var b = new StringBuilder("Since " + since.replace('T', ' ').substring(0, 16) + "\n\n");
            b.append("Jobs applied: ").append(a.get("applied")).append("\nPeople who messaged on LinkedIn: ").append(a.get("linkedin")).append("\nEmail replies: ").append(a.get("replies"))
                    .append("\nAssessment invites: ").append(a.get("assessments")).append("\nInterview invites: ").append(a.get("interviews")).append("\nRejections: ").append(a.get("rejections")).append("\nNew job matches: ").append(a.get("matches")).append('\n');
            var due = db.rows("SELECT title, due FROM tasks WHERE done IS NULL AND due IS NOT NULL ORDER BY due LIMIT 10");
            if (!due.isEmpty()) b.append("\nComing up\n");
            for (var t : due) b.append("- ").append(((String) t.get("due")).replace('T', ' ')).append("  ").append(t.get("title")).append('\n');
            var news = db.rows("SELECT kind, who, subject FROM mail WHERE kind IN ('offer','interview','assessment','rejected','reply') AND at > ? ORDER BY at DESC LIMIT 30", since);
            if (!news.isEmpty()) b.append("\nEmails\n");
            for (var n : news) b.append("- ").append(n.get("kind")).append(": ").append(n.get("who")).append(" - ").append(n.get("subject")).append('\n');
            return new Report(line, b.toString());
        }
    }
}
