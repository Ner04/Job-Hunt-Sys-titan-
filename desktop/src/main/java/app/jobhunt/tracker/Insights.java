package app.jobhunt.tracker;

import app.jobhunt.database.Database;
import app.jobhunt.jobs.JobStore;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the person's own applications say about where replies come from. */
public final class Insights {
    private final Database db;
    private final JobStore jobs;

    public Insights(Database db, JobStore jobs) { this.db = db; this.jobs = jobs; }

    /** Open applications, the ones most likely to lead to a call first, and why. An order, not a promise. */
    public List<Map<String, Object>> likely() throws SQLException, IOException {
        synchronized (db) {
            var list = db.rows("SELECT id, company, title, status, channel, applied_on, min_years, description FROM jobs WHERE status IN ('applied','assessment','interview')");
            jobs.explain(list, false);
            var out = new ArrayList<Map<String, Object>>();
            for (var j : list) {
                var why = new ArrayList<String>();
                int score = 0;
                if (j.get("status").equals("interview")) { score += 60; why.add("already at interview"); }
                if (j.get("status").equals("assessment")) { score += 40; why.add("sent you an assessment"); }
                if ("referral".equals(j.get("channel"))) { score += 25; why.add("referral"); }
                if ("email".equals(j.get("channel"))) { score += 12; why.add("you wrote to the recruiter"); }
                if (j.get("match") instanceof Integer m) { score += m >= 80 ? 25 : m >= 60 ? 12 : 0; if (m >= 60) why.add(m + "% match"); }
                long days = j.get("applied_on") instanceof String d ? ChronoUnit.DAYS.between(LocalDate.parse(d), LocalDate.now()) : 0;
                score += days <= 7 ? 15 : days <= 14 ? 8 : days <= 30 ? 0 : -25;
                why.add(days == 0 ? "sent today" : days == 1 ? "sent yesterday" : "sent " + days + " days ago");
                j.keySet().retainAll(List.of("id", "company", "title", "status"));
                j.put("score", score); j.put("why", String.join(", ", why)); j.put("chance", score >= 40 ? "Strong" : score >= 20 ? "Fair" : "Low");
                out.add(j);
            }
            out.sort(Comparator.comparing(j -> -(Integer) j.get("score")));
            return out;
        }
    }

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
