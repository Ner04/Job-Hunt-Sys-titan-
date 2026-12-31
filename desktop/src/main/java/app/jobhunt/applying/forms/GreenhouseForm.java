package app.jobhunt.applying.forms;

import app.jobhunt.applying.Browser;
import app.jobhunt.jobs.Boards;
import app.jobhunt.jobs.Matcher;
import app.jobhunt.profile.Profile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** A Greenhouse application form: which questions it asks, and how to type the answers in. */
public final class GreenhouseForm implements Form {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String TEST = System.getenv("JOBHUNT_TEST_BASE");

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    static String page(String board, String id) {
        return TEST != null ? TEST + "/form/" + enc(board) + "/" + enc(id) : "https://job-boards.greenhouse.io/embed/job_app?for=" + enc(board) + "&token=" + enc(id);
    }

    /** The questions, or null when the job is no longer open. */
    public static List<Question> questions(String board, String id) throws IOException {
        String url = TEST != null ? TEST + "/questions/" + enc(board) + "/" + enc(id) : "https://boards-api.greenhouse.io/v1/boards/" + enc(board) + "/jobs/" + enc(id) + "?questions=true";
        try {
            var res = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).header("User-Agent", "jobhunt-desktop/1.0").build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 404) return null;
            if (res.statusCode() != 200) throw new IOException("The job board answered with error " + res.statusCode() + ".");
            return parse(JSON.readTree(res.body()));
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Stopped"); }
    }

    static List<Question> parse(JsonNode job) {
        var out = new ArrayList<Question>();
        for (String part : List.of("questions", "location_questions")) for (JsonNode q : job.path(part)) add(out, q);
        for (JsonNode part : job.path("compliance")) for (JsonNode q : part.path("questions")) add(out, q);
        return out;
    }

    private static void add(List<Question> out, JsonNode q) {
        JsonNode f = q.path("fields").path(0);
        String type = f.path("type").asText(), label = Boards.text(q.path("label").asText()).replaceAll("\\s+", " ").strip(), name = f.path("name").asText();
        // The page adds up the hidden map fields itself once a place is chosen.
        if (name.isEmpty() || name.equals("latitude") || name.equals("longitude")) return;
        var options = new ArrayList<String>();
        for (JsonNode v : f.path("values")) options.add(v.path("label").asText().strip());
        String kind = switch (type) { case "input_file" -> "file"; case "textarea" -> "long"; case "multi_value_single_select" -> "one"; case "multi_value_multi_select" -> "many"; default -> "text"; };
        out.add(new Question(name.replace("[]", ""), label, q.path("required").asBoolean(), kind, List.copyOf(options)));
    }

    // ---------- Typing it in ----------

    private static final String READY = "() => !!document.querySelector('form input') && document.readyState !== 'loading'";

    private static final String FOCUS = "(id) => { const e = document.getElementById(id); if (!e || e.disabled) return null; e.scrollIntoView({ block: 'center' }); e.focus(); if (e.select && e.getAttribute('role') !== 'combobox') e.select(); return e.getAttribute('role') === 'combobox' ? 'list' : e.tagName.toLowerCase(); }";

    private static final String VALUE = "(id) => document.getElementById(id)?.value ?? null";

    private static final String SPOT = "const spot = e => { const r = e.getBoundingClientRect(); return { x: r.x + Math.min(r.width / 2, 60), y: r.y + r.height / 2 }; };";

    /** Where to click to open a list, or null when it is open already. */
    private static final String LIST = "(id) => { " + SPOT + " const e = document.getElementById(id); return e.getAttribute('aria-expanded') === 'true' ? null : spot(e.parentElement); }";

    /** Waits for the wanted choice to appear, and says where it is. */
    private static final String CHOICE = "async (id, want, loose) => { " + SPOT + """
              const e = document.getElementById(id), box = e.closest('.select') ?? e.closest('.select__container') ?? e.parentElement, tidy = s => s.toLowerCase().replace(/[^\\p{L}\\p{N}]+/gu, ' ').trim();
              for (let i = 0; i < 40; i++) {
                const list = [...document.querySelectorAll('.select__option')].filter(o => box.contains(o) || o.id.includes(id));
                const hit = list.find(o => tidy(o.innerText) === tidy(want)) ?? (loose ? list.find(o => tidy(o.innerText).startsWith(tidy(want))) : undefined);
                if (hit) { hit.scrollIntoView({ block: 'center' }); await new Promise(r => setTimeout(r, 60)); return spot(hit); }
                await new Promise(r => setTimeout(r, 100));
              }
              return null;
            }""";

    /** What a list shows as chosen, one on each line. */
    private static final String CHOSEN = "(id) => { const e = document.getElementById(id), box = e.closest('.select') ?? e.closest('.select__container') ?? e.parentElement; return [...box.querySelectorAll('.select__single-value, .select__multi-value__label')].map(x => x.innerText.trim()).join('\\n'); }";

    /** Boxes the form insists on that are still empty. */
    private static final String MISSING = """
            () => {
              const out = [], say = e => (e.closest('.select, .field-wrapper, .file-upload, fieldset')?.querySelector('label, legend, .label')?.innerText ?? document.querySelector(`label[for="${CSS.escape(e.id)}"]`)?.innerText ?? 'One question').replace('*', '').trim();
              for (const e of document.querySelectorAll('form [aria-required="true"], form [required]')) {
                if (e.classList.contains('file-upload')) { if (!e.querySelector('.file-upload__filename, [class*=filename]') && !e.querySelector('input[type=file]')?.files.length && !e.querySelector('textarea')?.value) out.push(say(e)); continue; }
                if (!('value' in e) || e.type === 'file' || !e.id) continue;
                const box = e.getAttribute('role') === 'combobox' && (e.closest('.select') ?? e.closest('.select__container'));
                if (box ? !box.querySelector('.select__single-value, .select__multi-value') : e.type === 'checkbox' ? !e.checked : !e.value.trim()) out.push(say(e));
              }
              return [...new Set(out)];
            }""";

    private static final String SUBMIT = "() => { " + SPOT + " const b = document.querySelector('form button[type=submit], form input[type=submit]'); if (!b || b.disabled) return null; b.scrollIntoView({ block: 'center' }); return spot(b); }";

    /** sent, person (a check that only a person may do), wrong (the form complained) or waiting. */
    private static final String RESULT = """
            () => {
              const seen = e => e && e.offsetParent !== null && e.getBoundingClientRect().height > 40, text = document.body.innerText;
              const form = document.querySelector('form button[type=submit]');
              if (/\\/confirmation\\b/.test(location.pathname) || (!form && /thank you for (applying|your (application|interest))|application (has been |was )?(received|submitted)/i.test(text))) return { state: 'sent' };
              if ([...document.querySelectorAll('iframe[src*="recaptcha"][src*="bframe"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]')].some(seen) || document.querySelector('[id^="security-input"], input[autocomplete="one-time-code"]') || /security code|verification code/i.test(text)) return { state: 'person' };
              const bad = [...document.querySelectorAll('.helper-text--error, [id$="-error"], [role="alert"]')].map(e => e.innerText.trim()).filter(Boolean);
              return bad.length ? { state: 'wrong', text: bad.slice(0, 3).join(' ') } : { state: 'waiting' };
            }""";

    private final Browser b;

    public GreenhouseForm(Browser b) { this.b = b; }

    @Override public List<Question> open(String board, String id) throws IOException {
        var questions = questions(board, id);
        if (questions == null) return null;
        b.go(page(board, id));
        for (int i = 0; i < 100; i++) { Browser.pause(300); if (b.run(READY).asBoolean()) { Browser.pause(700); return questions; } }
        throw new IOException("The form did not open.");
    }

    @Override public boolean fill(Question q, String answer) throws IOException {
        // Greenhouse calls the place question "candidate-location" on the page.
        String id = q.name().equals("location") && b.run(VALUE, "location").isNull() ? "candidate-location" : q.name(), kind = b.run(FOCUS, id).asText(null);
        if (kind == null || kind.equals("null")) return false;
        if (!kind.equals("list")) {
            if (answer.isEmpty()) b.key("Backspace", 8); else b.type(answer);
            Browser.pause(80);
            String shown = b.run(VALUE, id).asText("");
            // A phone box may add spaces or the country code as it is typed.
            return q.name().equals("phone") ? digits(shown).endsWith(digits(answer).substring(Math.max(0, digits(answer).length() - 8))) : shown.replace("\r", "").strip().equals(answer);
        }
        for (String was = b.run(CHOSEN, id).asText(""); !was.isEmpty(); was = b.run(CHOSEN, id).asText("")) {
            b.key("Backspace", 8);
            Browser.pause(80);
            if (b.run(CHOSEN, id).asText("").equals(was)) break;
        }
        if (answer.isEmpty()) return b.run(CHOSEN, id).asText("").isEmpty();
        boolean place = id.equals("candidate-location");
        for (String one : answer.split("\n")) if (!pick(id, one, place || q.options().isEmpty() || q.options().size() > 50, place)) return false;
        String shown = b.run(CHOSEN, id).asText("");
        return place ? !shown.isEmpty() : Matcher.norm(shown).equals(Matcher.norm(answer));
    }

    private boolean click(JsonNode spot) throws IOException {
        if (!spot.has("x")) return false;
        b.click(spot.get("x").asDouble(), spot.get("y").asDouble());
        Browser.pause(150);
        return true;
    }

    private boolean pick(String id, String choice, boolean search, boolean loose) throws IOException {
        click(b.run(LIST, id));
        if (search) b.type(choice);
        return click(b.run(CHOICE, id, choice, loose));
    }

    @Override public void country(String name) throws IOException { if (b.run(FOCUS, "country").asText("").equals("list")) pick("country", name, true, true); }

    /** The country a phone number belongs to, for the codes seen most often. */
    public static String country(Profile p) {
        String n = p.phone().replaceAll("[^+\\d]", "");
        if (n.startsWith("+91") || n.length() == 10 && !n.startsWith("+")) return "India";
        for (String[] c : new String[][] {{"+44", "United Kingdom"}, {"+65", "Singapore"}, {"+971", "United Arab Emirates"}, {"+49", "Germany"}, {"+61", "Australia"}, {"+1", "United States"}}) if (n.startsWith(c[0])) return c[1];
        return null;
    }

    private static String digits(String s) { return s.replaceAll("\\D", ""); }

    @Override public void resume(Path file) throws IOException { b.attach("#resume, input[type=file][name*=resume]", file); Browser.pause(900); }

    @Override public List<String> missing() throws IOException { var out = new ArrayList<String>(); b.run(MISSING).forEach(x -> out.add(x.asText())); return out; }

    @Override public boolean submit() throws IOException { return click(b.run(SUBMIT)); }

    @Override public JsonNode result() throws IOException { return b.run(RESULT); }
}
