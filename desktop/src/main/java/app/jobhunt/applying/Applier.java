package app.jobhunt.applying;

import app.jobhunt.account.Account;
import app.jobhunt.ai.Ai;
import app.jobhunt.applying.forms.Form;
import app.jobhunt.applying.forms.GreenhouseForm;
import app.jobhunt.applying.forms.Question;
import app.jobhunt.common.Settings;
import app.jobhunt.common.SettingsStore;
import app.jobhunt.jobs.Boards;
import app.jobhunt.jobs.JobStore;
import app.jobhunt.notification.Notifier;
import app.jobhunt.profile.Answers;
import app.jobhunt.profile.Profile;
import app.jobhunt.profile.ProfileStore;
import app.jobhunt.profile.Resumes;
import app.jobhunt.tracker.Applications;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fills in application forms one at a time, and says each step out loud. It stops at any question the person has not answered,
 * and sends nothing until they have pressed Send for that one application.
 */
public final class Applier implements AutoCloseable {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    /** Thrown inside the run when the person presses Stop. */
    private static final class Stopped extends RuntimeException {}
    /** This job cannot be finished here; the reason goes in the log and the next job starts. */
    private static final class NextJob extends RuntimeException { NextJob(String why) { super(why); } }

    /** One filled-in answer. from: Profile, Saved, You, or Empty. */
    private static final class Answer {
        final Question q; String value; String from; int used;
        Answer(Question q, String value, String from, int used) { this.q = q; this.value = value; this.from = from; this.used = used; }
    }

    private final Applications applications;
    private final JobStore listings;
    private final Answers known;
    private final ProfileStore profiles;
    private final SettingsStore settings;
    private final Ai ai;
    private final Resumes resumes;
    private final Path dir;
    private final Notifier notifier;
    private final List<Map<String, Object>> log = new ArrayList<>();
    private Thread worker;
    private boolean on, paused, stop;
    /** Send was pressed on the form, and the page has not answered yet. */
    private boolean pressed;
    /** What the run is waiting for: "", ask, review or help. */
    private String wait = "", reply, helpText = "";
    private Question question;
    private String suggestion = "";
    /** The suggestion was written by AI. */
    private boolean drafted;
    /** AI failed once in this run, so the other questions do not wait for it. */
    private boolean aiDown;
    private Map<String, Object> job;
    private List<Answer> answers = List.of();
    private int at, total, sent, kept;
    private long version;
    private Browser browser;
    private Form form;

    public Applier(Applications applications, JobStore listings, Answers known, ProfileStore profiles, SettingsStore settings, Ai ai, Resumes resumes, Path dir, Notifier notifier) {
        this.applications = applications; this.listings = listings; this.known = known; this.profiles = profiles; this.settings = settings; this.ai = ai; this.resumes = resumes;
        this.dir = dir; this.notifier = notifier; }

    // ---------- What the screen sees and does ----------

    public synchronized Map<String, Object> state() {
        var m = new LinkedHashMap<String, Object>();
        m.put("on", on); m.put("paused", paused); m.put("wait", wait); m.put("at", at); m.put("total", total); m.put("sent", sent); m.put("kept", kept); m.put("version", version);
        m.put("log", List.copyOf(log));
        m.put("help", helpText);
        if (job != null) m.put("job", Map.of("id", job.get("id"), "title", job.get("title"), "company", job.get("company")));
        if (question != null) m.put("question", Map.of("name", question.name(), "label", question.label(), "kind", question.kind(), "options", question.options(), "suggestion", suggestion, "drafted", drafted,
                "remember", !Question.personal(question) && !Question.consent(question), "consent", Question.consent(question)));
        m.put("answers", answers.stream().map(a -> Map.of("name", a.q.name(), "label", a.q.label(), "kind", a.q.kind(), "options", a.q.options(), "required", a.q.required(), "value", a.value, "from", a.from, "used", a.used)).toList());
        return m;
    }

    public synchronized boolean running() { return on; }

    /** One job, or everything under To apply when id is null. */
    public synchronized void start(Long id) throws SQLException, IOException {
        if (on) throw new IllegalArgumentException("jobHunt is already applying. Finish or stop that first.");
        Profile p = profiles.load();
        if (p == null || p.name().isBlank() || p.email().isBlank()) throw new IllegalArgumentException("Add your name and email under Profile first.");
        if (!resumes.any()) throw new IllegalArgumentException("Add your resume under Profile first. Every form asks for it.");
        if (Browser.find() == null) throw new IllegalArgumentException("Install Google Chrome or Microsoft Edge first. jobHunt fills in forms there.");
        int left = settings.load().dailyCap() - applications.sentToday();
        if (left <= 0) throw new IllegalArgumentException("You have reached your limit of " + settings.load().dailyCap() + " applications for today. You can change it in Settings.");
        var jobs = id == null ? applications.toApply() : List.of(applications.job(id));
        if (id != null && !Boards.CAN_FILL.contains(jobs.getFirst().get("source"))) throw new IllegalArgumentException("jobHunt cannot fill in this company's form yet. Open the job page and apply there.");
        if (jobs.isEmpty()) throw new IllegalArgumentException("Save the jobs you like first. They wait under To apply.");
        if (id != null) applications.keep(id);
        on = true; paused = stop = aiDown = false; wait = ""; log.clear(); at = sent = kept = 0; answers = List.of(); question = null; job = null; total = jobs.size();
        changed();
        worker = Thread.ofVirtual().name("applier").start(() -> run(jobs, left));
    }

    public synchronized void pause(boolean yes) { if (on) { paused = yes; changed(); } }

    public synchronized void stop() { if (on) { stop = true; paused = false; changed(); } }

    public synchronized void answer(String text, boolean remember) throws SQLException {
        if (!wait.equals("ask")) return;
        String a = Question.fits(question, text);
        if (remember && !a.isEmpty() && !Question.personal(question) && !Question.consent(question)) known.save(question.label(), a);
        resolve(a);
    }

    /** From the page that lists every answer. The form on screen is changed before anything can be sent. */
    public void edit(String name, String text) throws IOException {
        Answer a; Form f;
        synchronized (this) {
            if (!wait.equals("review")) throw new IllegalArgumentException("This application is no longer waiting for you.");
            a = answers.stream().filter(x -> x.q.name().equals(name) && !x.q.kind().equals("file")).findFirst().orElseThrow(() -> new IllegalArgumentException("That answer cannot be changed here."));
            f = form;
        }
        String v = Question.fits(a.q, text);
        if (!f.fill(a.q, v)) throw new IllegalArgumentException("The form did not accept that. Change it in the browser window instead.");
        synchronized (this) { a.value = v; a.from = "You"; changed(); }
    }

    public synchronized void decide(boolean send) { if (wait.equals("review") || (wait.equals("help") && !send)) resolve(send ? "send" : "draft"); }
    public synchronized void carryOn() { if (wait.equals("help")) resolve("done"); }

    private void resolve(String r) { reply = r; wait = ""; changed(); }
    private void changed() { version++; notifyAll(); }

    // ---------- The run ----------

    private synchronized void say(String kind, String text) {
        var m = new LinkedHashMap<String, Object>();
        m.put("n", log.size()); m.put("kind", kind); m.put("at", LocalTime.now().format(CLOCK)); m.put("text", text);
        if (kind.equals("job")) m.put("company", job.get("company"));
        log.add(m);
        changed();
    }

    /** Every step passes through here, so Pause and Stop work between any two of them. */
    private synchronized void step() {
        while (paused && !stop) hold();
        if (stop) throw new Stopped();
    }

    private void hold() { try { wait(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); stop = true; } }

    private String wait(String what, String title, String text) {
        synchronized (this) { reply = null; wait = what; changed(); }
        notifier.show(title, text);
        synchronized (this) {
            while (reply == null && !stop) hold();
            wait = ""; question = null; helpText = "";
            changed();
            if (reply == null) throw new Stopped();
            return reply;
        }
    }

    /** A copy under the name the person gave it, since the employer sees that name. */
    private Path named(Resumes.Pick r) throws IOException {
        Path out = dir.resolve("outgoing").resolve(r.sendAs());
        java.nio.file.Files.createDirectories(out.getParent());
        return java.nio.file.Files.copy(r.file(), out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private void run(List<Map<String, Object>> jobs, int left) {
        try {
            for (var j : jobs) {
                synchronized (this) { job = j; at++; pressed = false; answers = List.of(); }
                step();
                if (sent >= left) { say("log", "That is your limit for today. The rest stay under To apply."); break; }
                say("job", (String) j.get("title"));
                try { one(j); }
                catch (NextJob e) { say("log", e.getMessage()); }
                catch (IOException e) {
                    if (stop) throw new Stopped();
                    applications.draft(id(j)); kept++;
                    say("log", e.getMessage() + " Not sent. Kept as a draft.");
                    if (browser != null && !browser.open()) { browser.close(); browser = null; }
                }
            }
        } catch (Stopped e) {
            boolean open = !answers.isEmpty() && job != null;
            if (open) try { applications.draft(id(job)); kept++; } catch (SQLException x) { x.printStackTrace(); }
            say("log", open && pressed ? "You stopped before the page confirmed. It is kept as a draft, but check your email before you apply again." : open ? "You stopped here. This form is kept as a draft." : "You stopped here.");
        } catch (Exception e) {
            e.printStackTrace();
            say("log", "Something went wrong, so applying has stopped. Nothing more was sent.");
        } finally {
            Browser b = browser; browser = null;
            if (b != null) b.close();
            synchronized (this) { on = paused = false; wait = ""; question = null; answers = List.of(); changed(); }
        }
    }

    private static long id(Map<String, Object> j) { return ((Number) j.get("id")).longValue(); }

    private void one(Map<String, Object> j) throws IOException, SQLException {
        long id = id(j);
        String board = (String) j.get("board"), ext = (String) j.get("ext_id"), company = (String) j.get("company");
        String before = applications.appliedBefore(company, (String) j.get("title"));
        if (before != null) throw new NextJob("Skipped. You applied to this job on " + before + ".");
        say("log", "You have not applied here before");
        step();
        if (!Boards.CAN_FILL.contains(j.get("source"))) throw new NextJob("jobHunt cannot fill in this company's form yet. Open the job page and apply there.");
        String full = applications.full(company, id);
        if (full != null) throw new NextJob("Skipped. " + full);
        Settings s = settings.load();
        Object years = j.get("min_years");
        if (years != null) say("log", "Asks for " + years + "+ years, and you have " + trim(s.myYears()));
        step();
        if (browser == null) browser = new Browser(dir.resolve("browser"));
        var form = Form.of((String) j.get("source"), browser);
        synchronized (this) { this.form = form; }
        var questions = form.open(board, ext);
        if (questions == null) { listings.closed(id); throw new NextJob("This job is no longer open."); }
        say("log", "The job is still open, and its form is on screen");

        Profile p = profiles.load();
        var list = new ArrayList<Answer>();
        synchronized (this) { answers = list; }
        var done = new ArrayList<String>();
        var unknown = new ArrayList<Question>();
        // The resume goes first, because some forms fill in boxes from it.
        var order = new ArrayList<>(questions);
        order.sort(java.util.Comparator.comparing(q -> !q.name().equals("resume")));
        for (var q : order) {
            step();
            if (q.kind().equals("file")) {
                if (q.name().equals("resume")) {
                    var r = resumes.pick(j);
                    form.resume(named(r));
                    put(list, new Answer(q, r.sendAs(), "Profile", 0));
                    say("log", "Attached " + r.sendAs() + (r.why().isEmpty() ? "" : ", because " + r.why()));
                } else if (q.required()) unknown.add(q);
                else put(list, new Answer(q, "", "Empty", 0));
                continue;
            }
            String v = Question.fromProfile(q, p), from = "Profile";
            int used = 0;
            if (v == null && !Question.askAgain(q, s)) {
                var a = known.find(q.label());
                if (a != null) { v = (String) a.get("a"); used = ((Number) a.get("used")).intValue() + 1; from = "Saved"; if (q.kind().equals("one")) v = Question.option(q, v); }
            }
            if (v == null) { if (q.required()) unknown.add(q); else put(list, new Answer(q, "", "Empty", 0)); continue; }
            if (q.name().equals("phone")) { String c = GreenhouseForm.country(p); if (c != null) form.country(c); }
            if (!form.fill(q, v)) { if (q.required()) unknown.add(q); else put(list, new Answer(q, "", "Empty", 0)); continue; }
            put(list, new Answer(q, v, from, used));
            if (from.equals("Saved")) { known.used(q.label()); say("log", "Used your saved answer: " + Question.brief(q.label())); }
            else done.add(q.label());
        }
        if (!done.isEmpty()) say("log", "Filled in " + join(done));
        for (var q : unknown) {
            step();
            if (q.kind().equals("file")) { if (!help("This form also wants a file: " + q.label() + ". Attach it in the browser window, then carry on.", company)) { draft(id); return; } put(list, new Answer(q, "Attached by you", "You", 0)); continue; }
            var before2 = known.find(q.label());
            String hint = before2 != null ? (String) before2.get("a") : Question.key(q.label()).equals("expected salary") && s.payLow() != null ? trim(s.payLow()) : "";
            boolean ours = false;
            if ((hint.isEmpty() || Question.aboutThem(q)) && !aiDown && Question.open(q) && ai.on()) { String d = draft(q, j); if (!d.isEmpty()) { hint = d; ours = true; } step(); }
            while (true) {
                synchronized (this) { question = q; suggestion = hint; drafted = ours; }
                say("ask", Question.brief(q.label()));
                String a = wait("ask", "jobHunt has a question", q.label());
                say("me", a.replace("\n", ", "));
                step();
                if (form.fill(q, a)) { put(list, new Answer(q, a, "You", 0)); say("log", "Filled it in"); break; }
                say("log", "The form did not accept that answer");
                hint = a; ours = false;
            }
        }
        for (int tries = 0; ; tries++) {
            step();
            var missing = form.missing();
            if (missing.isEmpty()) break;
            if (tries == 3) throw new IOException("The form still has empty boxes: " + String.join(", ", missing) + ".");
            if (!help("Please fill this in yourself in the browser window, then carry on: " + String.join(", ", missing) + ".", company)) { draft(id); return; }
        }
        list.sort(java.util.Comparator.comparingInt(a -> questions.indexOf(a.q)));
        long filled = list.stream().filter(a -> !a.value.isEmpty()).count(), empty = list.size() - filled;
        if (empty > 0) say("log", "Left " + empty + (empty == 1 ? " optional question" : " optional questions") + " empty");
        say("log", "All " + filled + " answers are filled in");
        if (wait("review", "Ready to send", j.get("title") + " at " + company).equals("draft")) { draft(id); return; }
        step();
        // Checked again at the last moment, because the review can wait for hours.
        if (applications.appliedBefore(company, (String) j.get("title")) != null) throw new NextJob("Skipped. You have applied to this job in the meantime.");
        var still = form.missing();
        if (!still.isEmpty()) throw new IOException("The form has empty boxes again: " + String.join(", ", still) + ".");
        pressed = true;
        if (!form.submit()) throw new IOException("The Send button on the form did not work.");
        say("log", "Pressed Send. Waiting for the company's page to confirm.");
        send(form, id, company, list);
    }

    /** A first draft for the person to correct, or nothing. A form never fails because AI did. */
    private String draft(Question q, Map<String, Object> job) throws IOException, SQLException {
        say("log", "Writing a draft answer");
        try {
            String text = ai.draft(q.label(), job).path("answer").asText();
            if (text.isEmpty()) say("log", "Your resume does not answer this one");
            return text;
        } catch (Account.Refused e) {
            aiDown = true;
            say("log", "No draft this time. " + e.getMessage());
            return "";
        }
    }

    /** Only the company's own "thank you" counts as sent. */
    private void send(Form form, long id, String company, List<Answer> list) throws IOException, SQLException {
        for (int i = 0; ; i++) {
            Browser.pause(500);
            com.fasterxml.jackson.databind.JsonNode r;
            // The page is briefly gone while the next one loads.
            try { r = form.result(); } catch (IOException e) { if (!browser.open() || i > 80) { unsure(id, company, list); return; } continue; }
            String state = r.path("state").asText();
            if (state.equals("sent")) { sent(id, company, list); return; }
            if (state.equals("wrong") && i > 4) {
                String why = r.path("text").asText();
                if (help("The form has a complaint: " + Question.brief(why) + " Correct it in the browser window and press Submit there, then carry on.", company)) { i = 0; continue; }
                draft(id); return;
            }
            if (state.equals("person") && i > 4) {
                if (help("The site wants to check that you are a person. Finish that in the browser window and submit the form there, then carry on.", company)) { i = 0; continue; }
                draft(id); return;
            }
            if (i > 80) { unsure(id, company, list); return; }
        }
    }

    /** Never guess: a wrong "sent" hides a missed job, and a wrong "not sent" leads to a second application. */
    private void unsure(long id, String company, List<Answer> list) throws SQLException {
        if (help("The page did not say whether your application arrived. Look in the browser window or your email. Carry on if it was sent, or keep it as a draft if not.", company)) sent(id, company, list);
        else draft(id);
    }

    private void sent(long id, String company, List<Answer> list) throws SQLException {
        var m = new LinkedHashMap<String, String>();
        for (var a : list) if (!a.value.isEmpty()) m.put(a.q.label(), a.value);
        applications.sent(id, m);
        synchronized (this) { sent++; answers = List.of(); }
        say("good", "Sent to " + company);
    }

    private void draft(long id) throws SQLException {
        applications.draft(id);
        synchronized (this) { kept++; answers = List.of(); }
        say("log", "Not sent. Kept as a draft.");
    }

    /** Asks the person to do something in the browser window. False when they would rather keep a draft. */
    private boolean help(String text, String company) {
        synchronized (this) { helpText = text; }
        say("ask", "This part needs you");
        String r = wait("help", company + " needs you", text);
        return !r.equals("draft");
    }

    private synchronized void put(List<Answer> list, Answer a) { list.add(a); changed(); }
    private static String trim(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); }
    private static String join(List<String> l) {
        var x = l.stream().map(s -> Question.brief(s).toLowerCase().replace("linkedin", "LinkedIn").replace("github", "GitHub")).toList();
        return x.size() == 1 ? x.getFirst() : String.join(", ", x.subList(0, x.size() - 1)) + " and " + x.getLast();
    }

    @Override public void close() {
        stop();
        Thread w; Browser b;
        synchronized (this) { w = worker; b = browser; }
        if (w != null) w.interrupt();
        if (b != null) b.close();
    }
}
