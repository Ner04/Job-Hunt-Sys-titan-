package app.jobhunt.outreach;

import app.jobhunt.account.Account;
import app.jobhunt.ai.Ai;
import app.jobhunt.database.Database;
import app.jobhunt.mail.Gmail;
import app.jobhunt.notification.Reminders;
import app.jobhunt.profile.Profile;
import app.jobhunt.profile.ProfileStore;
import app.jobhunt.profile.Resumes;
import app.jobhunt.tracker.Applications;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Emails to recruiters and messages asking for referrals. Each one is read, changed and sent by the person, one at a time. */
public final class Outreach {
    /** A person writing by hand would not send more in a day, and Gmail starts to distrust the address. */
    static final int PER_DAY = 25;
    private static final Pattern MAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}"), LINK = Pattern.compile("https?://[^\\s<>\"')]+", Pattern.CASE_INSENSITIVE),
            YEARS = Pattern.compile("(\\d{1,2})\\s*(?:\\+|-|–|to)?\\s*\\d{0,2}\\s*\\+?\\s*(?:years|yrs)", Pattern.CASE_INSENSITIVE), ROLE = Pattern.compile("(?im)^.{0,30}?(?:hiring|role|position|title|looking for|opening)\\s*(?:for|an?|:|-)*\\s*([A-Za-z][^\\n,.!|]{4,70})");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Database db;
    private final Applications applications;
    private final Reminders reminders;
    private final Resumes resumes;
    private final ProfileStore profiles;

    public Outreach(Database db, Applications applications, Reminders reminders, Resumes resumes, ProfileStore profiles) { this.db = db; this.applications = applications; this.reminders = reminders; this.resumes = resumes; this.profiles = profiles; }

    static List<String> all(Pattern p, String text) {
        var out = new LinkedHashSet<String>();
        var m = p.matcher(text);
        while (m.find()) out.add(m.group().replaceAll("[.,;:]+$", ""));
        return List.copyOf(out);
    }

    /** Sent messages, newest first, and whether that person has written back since. */
    public Map<String, Object> all() throws SQLException {
        synchronized (db) {
            var list = db.rows("SELECT id, at, kind, addr, who, company, title, subject, body, resume, job_id, EXISTS(SELECT 1 FROM mail m WHERE lower(m.addr)=lower(emails.addr) AND emails.addr<>'' AND m.at>emails.at) AS replied FROM emails ORDER BY id DESC LIMIT 200");
            return Map.of("sent", list, "today", today(), "limit", PER_DAY);
        }
    }

    private int today() throws SQLException { return db.count("SELECT COUNT(*) AS n FROM emails WHERE addr<>'' AND at>=?", LocalDate.now().toString()); }

    private Profile me() throws SQLException, IOException {
        Profile p = profiles.load();
        if (p == null || p.name().isBlank()) throw new IllegalArgumentException("Add your name under Profile first.");
        return p;
    }

    private static String sign(Profile p) {
        var l = new ArrayList<>(List.of(p.name(), p.phone(), p.linkedin()));
        l.removeIf(String::isBlank);
        return "\n\nRegards,\n" + String.join("\n", l);
    }

    private static String facts(Profile p) {
        String role = p.work().isEmpty() ? "" : p.work().getFirst().title(), at = p.work().isEmpty() ? "" : p.work().getFirst().company();
        return "I am " + (role.isBlank() ? "a developer" : (role.matches("(?i)[aeiou].*") ? "an " : "a ") + role + (at.isBlank() ? "" : " at " + at)) + (p.skills().isEmpty() ? "." : ", working mostly with " + String.join(", ", p.skills().subList(0, Math.min(4, p.skills().size()))) + ".");
    }

    /** What the post says, and a draft. Addresses and links are only ever taken from the post itself. */
    public Map<String, Object> post(String text, Ai ai) throws SQLException, IOException {
        text = text == null ? "" : text.strip();
        if (text.length() < 20) throw new IllegalArgumentException("Paste the whole post.");
        if (text.length() > 20_000) throw new IllegalArgumentException("That is too long. Paste only the post.");
        Profile p = me();
        var m = new LinkedHashMap<String, Object>();
        m.put("emails", all(MAIL, text)); m.put("links", all(LINK, text)); m.put("ai", false); m.put("note", "");
        String company = "", role = "", person = "", subject = "", body = "", place = "";
        Integer years = null;
        var concerns = new ArrayList<String>();
        if (ai.on()) try {
            JsonNode r = ai.write("post", JSON.createObjectNode().put("post", text));
            company = r.path("company").asText().strip(); role = r.path("role").asText().strip(); person = r.path("person").asText().strip(); place = r.path("place").asText().strip();
            years = r.path("years").isInt() ? r.get("years").asInt() : null;
            r.path("concerns").forEach(c -> concerns.add(c.asText()));
            if (r.path("contract").asBoolean() && concerns.stream().noneMatch(c -> c.toLowerCase().contains("contract"))) concerns.add("contract work");
            subject = r.path("subject").asText().strip(); body = r.path("body").asText().strip();
            m.put("ai", true);
        } catch (Account.Refused e) { m.put("note", e.getMessage() + " This is the plain draft."); }
        if (!(Boolean) m.get("ai")) {
            var y = YEARS.matcher(text); if (y.find()) years = Integer.valueOf(y.group(1));
            var r = ROLE.matcher(text); if (r.find()) { String[] at = r.group(1).strip().split("\\s+at\\s+", 2); role = at[0]; if (at.length > 1) company = at[1].strip(); }
            if (Pattern.compile("\\b(c2c|contract|w2|third.party payroll)\\b", Pattern.CASE_INSENSITIVE).matcher(text).find()) concerns.add("may be contract work");
            subject = (role.isEmpty() ? "Your hiring post" : role) + ", " + p.name();
            body = "I saw your post" + (role.isEmpty() ? "" : " about the " + role + " role") + " and would like to be considered. " + facts(p) + "\n\nMy resume is attached. Could we speak for a few minutes this week?";
        }
        if (Pattern.compile("\\b(joining|registration|training|processing|security|refundable) (fee|deposit|charges?)\\b", Pattern.CASE_INSENSITIVE).matcher(text).find()) concerns.add("mentions a fee, which real employers do not ask for");
        var job = new HashMap<String, Object>(Map.of("title", role, "company", company, "description", text));
        m.put("company", company); m.put("role", role); m.put("person", person); m.put("place", place); m.put("years", years); m.put("concerns", concerns.stream().distinct().toList());
        m.put("subject", subject); m.put("body", (person.isEmpty() ? "Hello," : "Hi " + person + ",") + "\n\n" + body + sign(p)); m.put("resume", resumes.choice(job));
        return m;
    }

    /** b: person, known, company, title, link, length. */
    public Map<String, Object> referral(JsonNode b, Ai ai) throws SQLException, IOException {
        Profile p = me();
        String person = b.path("person").asText().strip(), company = b.path("company").asText().strip(), title = b.path("title").asText().strip(), link = b.path("link").asText().strip(), length = b.path("length").asText("email");
        if (person.isEmpty() || company.isEmpty()) throw new IllegalArgumentException("Write who you are asking and the company.");
        if (person.length() > 200 || company.length() > 200 || title.length() > 200 || !List.of("email", "message", "note").contains(length)) throw new IllegalArgumentException("That does not look right. Check what you typed.");
        String what = (title.isEmpty() ? "an open role" : "the " + title + " role") + " at " + company, first = person.split("\\s+")[0], subject = "", body = "", note = "";
        boolean written = false;
        if (ai.on()) try {
            JsonNode r = ai.write("referral", JSON.createObjectNode().put("person", person).put("known", b.path("known").asText()).put("job", what + "\n" + b.path("description").asText()).put("length", length).put("about", company));
            subject = r.path("subject").asText().strip(); body = r.path("body").asText().strip(); written = true;
        } catch (Account.Refused e) { note = e.getMessage() + " This is the plain draft."; }
        if (!written) {
            subject = "Referral for " + what;
            body = length.equals("note") ? "I am applying for " + what + " and wondered if you would be open to referring me. Happy to send my resume. No problem if not."
                    : "I am applying for " + what + ", and I wondered if you would be open to referring me. " + facts(p) + "\n\nI can send my resume and the job link. No problem at all if it is not possible.";
        }
        body = body.replaceFirst("^(?i)(hi|hello|dear)\\b[^\\n]{0,40},?\\s*\\n+", "");
        String text = "Hi " + first + "," + (length.equals("note") ? " " : "\n\n") + body + (!link.isEmpty() && !length.equals("note") ? "\n\nJob link: " + link : "") + (length.equals("email") ? sign(p) : length.equals("message") ? "\n\nThank you,\n" + p.name() : "");
        if (length.equals("note") && text.length() > 300) text = text.substring(0, text.lastIndexOf(' ', 296)) + "...";
        return Map.of("subject", length.equals("email") ? subject : "", "body", text, "ai", written, "note", note, "resume", resumes.any() ? resumes.choice(new HashMap<>(Map.of("title", title, "company", company))) : Map.of());
    }

    /**
     * b: kind (post or referral), to, who, company, title, subject, body, resume (id or null), job, follow (days or 0), force.
     * With no address it only records a message that the person sent elsewhere, such as on LinkedIn.
     */
    public synchronized Map<String, Object> send(JsonNode b, Gmail gmail) throws SQLException, IOException, MessagingException {
        String kind = b.path("kind").asText(), to = b.path("to").asText().strip(), who = b.path("who").asText().strip(), company = b.path("company").asText().strip(), title = b.path("title").asText().strip(), subject = b.path("subject").asText().replaceAll("\\s+", " ").strip(), body = b.path("body").asText().strip();
        boolean mail = !to.isEmpty(), force = b.path("force").asBoolean();
        if (!List.of("post", "referral").contains(kind)) throw new IllegalArgumentException("Choose what kind of message this is.");
        if (kind.equals("post") && !mail) throw new IllegalArgumentException("Write the recruiter's email address.");
        if (mail && !MAIL.matcher(to).matches()) throw new IllegalArgumentException("Write one email address.");
        if (company.isEmpty() || (kind.equals("post") && title.isEmpty())) throw new IllegalArgumentException("Fill in the company and the role, so that your tracker is right.");
        if (body.isEmpty() || body.length() > 10_000 || (mail && (subject.isEmpty() || subject.length() > 200))) throw new IllegalArgumentException("Write a subject and a message first.");
        Resumes.Pick r = mail && b.hasNonNull("resume") ? resumes.byId(b.get("resume").asLong(), "") : null;
        if (mail) {
            if (today() >= PER_DAY) throw new IllegalArgumentException("You have sent " + PER_DAY + " today. Send the rest tomorrow, so that Gmail does not treat you as spam.");
            if (!force) warn(to, kind.equals("post") ? applications.appliedBefore(company, title) : null, title, company);
            gmail.send(to, me().name(), subject, body, r == null ? null : r.file(), r == null ? null : r.sendAs());
        }
        Long job = b.hasNonNull("job") ? b.get("job").asLong() : null;
        // The email has gone, so from here on nothing may fail in a way that invites a second one.
        String problem = "";
        try {
            if (kind.equals("post")) job = applications.add(new HashMap<>(Map.of("company", company, "title", title, "channel", "email", "status", "applied", "notes", "Wrote to " + to)), true);
            int days = b.path("follow").asInt();
            if (days > 0 && days <= 60) reminders.add(cut("Follow up with " + (who.isEmpty() ? company : who + " at " + company), 200), "followup", LocalDate.now().plusDays(days) + "T10:00", job);
        } catch (RuntimeException | SQLException | IOException e) { e.printStackTrace(); problem = "It was sent, but could not be added to your tracker."; }
        synchronized (db) { db.run("INSERT INTO emails(at, kind, addr, who, company, title, subject, body, resume, job_id) VALUES(?,?,?,?,?,?,?,?,?,?)", Database.now(), kind, to, who, company, title, subject, body, r == null ? "" : r.name(), job); }
        return Map.of("ok", true, "problem", problem);
    }

    private void warn(String to, String applied, String title, String company) throws SQLException {
        synchronized (db) { for (var r : db.rows("SELECT at FROM emails WHERE lower(addr)=lower(?) ORDER BY id DESC LIMIT 1", to)) throw new Applications.Duplicate("You already wrote to " + to + " on " + ((String) r.get("at")).substring(0, 10) + "."); }
        if (applied != null) throw new Applications.Duplicate("You already applied to " + title + " at " + company + " on " + applied + ".");
    }

    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }
}
