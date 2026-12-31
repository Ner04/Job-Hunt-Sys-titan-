package app.jobhunt.ai;

import app.jobhunt.database.Database;
import app.jobhunt.profile.Profile;
import app.jobhunt.profile.ProfileStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.Map;

/** Asks the server for drafts. Off until the person turns it on, because their work history then leaves this computer. */
public final class Ai {
    public interface Server { JsonNode ask(String path, JsonNode body) throws IOException; }

    private static final ObjectMapper JSON = new ObjectMapper();
    private final Database db;
    private final ProfileStore profiles;
    private final Server server;

    public Ai(Database db, ProfileStore profiles, Server server) { this.db = db; this.profiles = profiles; this.server = server; }

    public boolean on() throws SQLException { return "1".equals(db.get("ai")); }
    public void turn(boolean on) throws SQLException { db.put("ai", on ? "1" : "0"); }

    private static ObjectNode body() { return JSON.createObjectNode().put("zone", ZoneId.systemDefault().getId()); }

    /** The token counts, which the server keeps, and whether drafts are on here. */
    public JsonNode usage() throws IOException, SQLException {
        var m = (ObjectNode) server.ask("/v1/ai/usage", body());
        return m.put("on", on());
    }

    /** job is null when the person is only trying it out. */
    public JsonNode draft(String question, Map<String, Object> job) throws IOException, SQLException {
        if (!on()) throw new IllegalArgumentException("Turn on AI drafts first.");
        Profile p = profiles.load();
        if (p == null) throw new IllegalArgumentException("Add your details under Profile first.");
        var b = body().put("question", question).put("applicant", facts(p));
        if (job != null) {
            String d = job.get("description") instanceof String t ? t : "";
            b.put("about", (String) job.get("company")).put("job", job.get("title") + " at " + job.get("company") + "\n" + d.substring(0, Math.min(d.length(), 6000)));
        }
        return server.ask("/v1/ai/answer", b);
    }

    /** Reads a hiring post and drafts the email, or drafts a message asking for a referral. what: post or referral. */
    public JsonNode write(String what, ObjectNode b) throws IOException, SQLException {
        Profile p = profiles.load();
        if (p == null) throw new IllegalArgumentException("Add your details under Profile first.");
        return server.ask("/v1/ai/" + what, b.put("zone", ZoneId.systemDefault().getId()).put("applicant", facts(p)));
    }

    /** What the person has done. Their name, contact details and links stay here. */
    static String facts(Profile p) {
        var s = new StringBuilder("Skills: ").append(String.join(", ", p.skills()));
        for (var w : p.work()) s.append("\n\nJob: ").append(w.title()).append(" at ").append(w.company()).append(", ").append(w.from()).append(" to ").append(w.here() ? "now" : w.to()).append('\n').append(w.about());
        for (var x : p.projects()) s.append("\n\nProject: ").append(x.name()).append(". Built with ").append(x.tech()).append('\n').append(x.about());
        for (var e : p.education()) s.append("\n\nEducation: ").append(e.degree()).append(", ").append(e.school()).append(", ").append(e.years());
        return s.toString();
    }
}
