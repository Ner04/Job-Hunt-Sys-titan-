package app.jobhunt.tracker;

import app.jobhunt.database.Database;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** What the person's own applications say about where replies come from. */
public final class Insights {
    private final Database db;

    public Insights(Database db) { this.db = db; }

    public Map<String, Object> read() throws SQLException {
        synchronized (db) {
            var out = new LinkedHashMap<String, Object>();
            // Uses the history, because a job now marked Rejected may have reached an interview first.
            out.put("channels", db.rows("""
                    SELECT COALESCE(channel,'other') AS channel, COUNT(*) AS sent,
                      SUM(EXISTS(SELECT 1 FROM events e WHERE e.job_id=jobs.id AND e.status IN ('assessment','interview','offer','rejected'))) AS answered,
                      SUM(EXISTS(SELECT 1 FROM events e WHERE e.job_id=jobs.id AND e.status IN ('assessment','interview','offer'))) AS positive
                    FROM jobs WHERE applied_on IS NOT NULL GROUP BY 1 ORDER BY sent DESC"""));
            var weeks = new ArrayList<Map<String, Object>>();
            LocalDate monday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            for (int i = 7; i >= 0; i--) {
                LocalDate from = monday.minusWeeks(i);
                weeks.add(Map.of("week", from.toString(), "n", db.count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on >= ? AND applied_on < ?", from.toString(), from.plusWeeks(1).toString())));
            }
            out.put("weeks", weeks);
            var far = new LinkedHashMap<String, Object>();
            far.put("Applied", db.count("SELECT COUNT(*) AS n FROM jobs WHERE applied_on IS NOT NULL"));
            for (String[] f : new String[][] {{"Got a reply", "'assessment','interview','offer','rejected'"}, {"Assessment", "'assessment'"}, {"Interview", "'interview'"}, {"Offer", "'offer'"}})
                far.put(f[0], db.count("SELECT COUNT(DISTINCT e.job_id) AS n FROM events e JOIN jobs j ON j.id=e.job_id WHERE j.applied_on IS NOT NULL AND e.status IN (" + f[1] + ")"));
            out.put("far", far);
            out.put("silent", db.rows("SELECT id, company, title, applied_on, channel FROM jobs WHERE status='applied' AND applied_on <= ? AND NOT EXISTS(SELECT 1 FROM tasks t WHERE t.job_id=jobs.id AND t.kind='followup') ORDER BY applied_on DESC LIMIT 50", LocalDate.now().minusDays(14).toString()));
            return out;
        }
    }
}
