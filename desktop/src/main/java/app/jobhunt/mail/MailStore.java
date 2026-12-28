package app.jobhunt.mail;

import app.jobhunt.database.Database;
import app.jobhunt.jobs.Matcher;
import app.jobhunt.tracker.Applications;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** Job emails that still need a decision, and what each one is about. */
public final class MailStore {
    private final Database db;
    private final Applications applications;

    public MailStore(Database db, Applications applications) { this.db = db; this.applications = applications; }

    public boolean seen(String key) throws SQLException { synchronized (db) { return !db.rows("SELECT 1 AS x FROM mail WHERE key=?", key).isEmpty(); } }

    public void save(String key, LocalDateTime at, String addr, String subject, MailRules.Found f) throws SQLException {
        synchronized (db) {
            db.atomically(() -> {
                if (db.run("INSERT OR IGNORE INTO mail(key,at,addr,subject,kind,who,title,channel,reply,n,due) VALUES(?,?,?,?,?,?,?,?,?,?,?)", key, at.toString(), addr, subject, f.kind(), f.who(), f.title(),
                        f.channel(), f.reply() ? 1 : 0, f.count(), f.due() == null ? null : f.due().toString()) == 0) return null;
                String what = switch (f.kind()) {
                    case "assessment" -> "Take the assessment: ";
                    case "interview" -> "Answer the interview invite: ";
                    case "unfinished" -> "Finish the application: ";
                    case "offer" -> "Answer the offer: ";
                    default -> null;
                };
                if (what == null) return null;
                long mail = ((Number) db.rows("SELECT id FROM mail WHERE key=?", key).getFirst().get("id")).longValue();
                String due = f.due() == null ? null : f.due().toString();
                // A second reminder about the same thing updates the first task.
                var same = db.rows("SELECT id FROM tasks WHERE done IS NULL AND kind=? AND who=?", f.kind(), f.who());
                if (!same.isEmpty()) db.run("UPDATE tasks SET told=CASE WHEN ? IS NULL OR ? IS due THEN told ELSE 0 END, due=COALESCE(?, due), mail_id=? WHERE id=?", due, due, due, mail, same.getFirst().get("id"));
                else db.run("INSERT INTO tasks(title,kind,due,who,mail_id,created,told) VALUES(?,?,?,?,?,?,?)", what + f.who(), f.kind(), due, f.who(), mail, Database.now(), f.due() != null && f.due().isBefore(LocalDateTime.now()) ? 3 : 0);
                return null;
            });
        }
    }

    /** Unhandled job mail, each with the tracked application it seems to be about and the status it suggests. */
    public List<Map<String, Object>> inbox() throws SQLException {
        synchronized (db) {
            var sent = db.rows("SELECT id, company, title, status, applied_on FROM jobs WHERE applied_on IS NOT NULL ORDER BY applied_on DESC");
            var out = db.rows("SELECT * FROM mail WHERE handled=0 ORDER BY at DESC LIMIT 300");
            for (var m : out) {
                String kind = (String) m.get("kind"), who = (String) m.get("who"), dom = ((String) m.get("addr")).replaceAll(".*@", "");
                var hits = sent.stream().filter(j -> { String w = Matcher.firstWord((String) j.get("company")); return !w.isEmpty() && (w.equals(Matcher.firstWord(who)) || (w.length() > 3 && dom.contains(w))); }).toList();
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
    }

    /** accept: update or add the application this mail is about. dismiss: just clear it. */
    public void handle(long id, String action, String title) throws SQLException, IOException {
        synchronized (db) {
            var m = inbox().stream().filter(x -> ((Number) x.get("id")).longValue() == id).findFirst().orElseThrow(() -> new IllegalArgumentException("That email has already been dealt with."));
            if (action.equals("accept")) {
                if (m.get("job") instanceof Map<?, ?> j) applications.mark(((Number) j.get("id")).longValue(), (String) m.get("kind"), null, null, true);
                else if (m.get("kind").equals("applied") && !"naukri".equals(m.get("channel"))) addFromMail(m, title);
                else throw new IllegalArgumentException("There is no matching application to update.");
            } else if (!action.equals("dismiss")) throw new IllegalArgumentException("Unknown action.");
            db.run("UPDATE mail SET handled=1 WHERE id=?", id);
        }
    }

    public int addAll() throws SQLException, IOException {
        synchronized (db) {
            int n = 0;
            // Emails that name the job come first, so the application gets a proper title.
            for (var first : inbox().stream().sorted(java.util.Comparator.comparing(x -> String.valueOf(x.get("title")).isBlank())).toList()) {
                // Look again each time: a LinkedIn email and a company email are often about one application.
                var m = inbox().stream().filter(x -> x.get("id").equals(first.get("id"))).findFirst().orElse(null);
                if (m == null || !m.get("kind").equals("applied") || "naukri".equals(m.get("channel"))) continue;
                if (!Boolean.TRUE.equals(m.get("tracked"))) { addFromMail(m, null); n++; }
                db.run("UPDATE mail SET handled=1 WHERE id=?", m.get("id"));
            }
            return n;
        }
    }

    private void addFromMail(Map<String, Object> m, String title) throws SQLException, IOException {
        String t = title != null && !title.isBlank() ? title : (String) m.get("title");
        applications.add(Map.of("company", (String) m.get("who"), "title", t == null || t.isBlank() ? "Role not given" : t, "status", "applied", "applied_on", ((String) m.get("at")).substring(0, 10), "channel", (String) m.get("channel")), true);
    }

    /** Emails the person should look at. Messages and possible marketing are not counted. */
    public long waiting() throws SQLException { return inbox().stream().filter(m -> !"linkedin".equals(m.get("kind")) && !"check".equals(m.get("kind")) && !Boolean.TRUE.equals(m.get("tracked"))).count(); }
}
