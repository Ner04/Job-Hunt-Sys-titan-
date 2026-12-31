package app.jobhunt.applying.forms;

import app.jobhunt.applying.Browser;
import app.jobhunt.jobs.Matcher;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Lever and Ashby forms. Their questions are read from the page, by the scripts in resources/forms. */
final class PageForm implements Form {
    private static final String TEST = System.getenv("JOBHUNT_TEST_BASE");
    private final Browser b;
    private final String site, script;
    /** Boxes that only accept something from their own list. */
    private final Set<String> lists = new HashSet<>();

    PageForm(Browser b, String site) { this.b = b; this.site = site; script = text(site) + text("page"); }

    private static String text(String name) {
        try (var in = PageForm.class.getResourceAsStream("/forms/" + name + ".js")) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        catch (IOException e) { throw new IllegalStateException(e); }
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    private JsonNode run(String call, Object... args) throws IOException { return b.run("async (...a) => { " + script + "\nreturn await (" + call + "); }", args); }

    @Override public List<Question> open(String board, String id) throws IOException {
        b.go(TEST != null ? TEST + "/" + site + "-form/" + enc(board) + "/" + enc(id) : site.equals("lever") ? "https://jobs.lever.co/" + enc(board) + "/" + enc(id) + "/apply" : "https://jobs.ashbyhq.com/" + enc(board) + "/" + enc(id) + "/application");
        int gone = 0;
        for (int i = 0; ; i++) {
            Browser.pause(300);
            String state;
            // The page may be swapped for another one while this runs.
            try { state = run("page.state()").asText(); } catch (IOException e) { if (!b.open() || i > 100) throw e; continue; }
            if (state.equals("open")) break;
            if (state.equals("closed") && ++gone > 6) return null;
            if (i > 100) throw new IOException("The form did not open.");
        }
        Browser.pause(900);
        lists.clear();
        var out = new ArrayList<Question>();
        for (JsonNode f : run("page.read()")) {
            var options = new ArrayList<String>();
            f.path("options").forEach(o -> options.add(o.asText()));
            String name = f.path("name").asText(), kind = f.path("kind").asText();
            if (f.path("list").asBoolean()) {
                lists.add(name);
                if (!name.equals("location")) { options.addAll(offered(name)); if (!options.isEmpty()) kind = "one"; }
            }
            out.add(new Question(name, f.path("label").asText(), f.path("required").asBoolean(), kind, List.copyOf(options)));
        }
        return out;
    }

    /** Opens a list for a moment to see what it offers. */
    private List<String> offered(String name) throws IOException {
        var out = new ArrayList<String>();
        if (!click(run("page.open(a[0])", name))) return out;
        Browser.pause(400);
        run("page.suggested()").forEach(x -> out.add(x.asText()));
        b.key("Escape", 27);
        Browser.pause(150);
        return out;
    }

    private boolean click(JsonNode spot) throws IOException {
        if (spot.path("done").asBoolean()) return true;
        if (!spot.has("x")) return false;
        b.click(spot.get("x").asDouble(), spot.get("y").asDouble());
        Browser.pause(150);
        return true;
    }

    private String shown(String name) throws IOException { return run("page.value(a[0])", name).asText("").replace("\r", "").strip(); }

    @Override public boolean fill(Question q, String answer) throws IOException {
        String name = q.name();
        if (lists.contains(name)) {
            if (!run("page.focus(a[0])", name).asBoolean()) return false;
            if (answer.isEmpty()) { b.key("Backspace", 8); Browser.pause(150); return shown(name).isEmpty(); }
            b.type(answer);
            boolean place = name.equals("location");
            return click(run("page.suggestion(a[0], a[1])", answer, place)) && (place ? !shown(name).isEmpty() : Matcher.norm(shown(name)).equals(Matcher.norm(answer)));
        }
        if (!q.options().isEmpty()) {
            for (int i = 0; i < q.options().size() && click(run("page.unwanted(a[0], a[1])", name, answer)); i++) { /* takes off one choice each time */ }
            if (answer.isEmpty()) return shown(name).isEmpty();
            for (String one : answer.split("\n")) if (!click(run("page.choose(a[0], a[1])", name, one))) return false;
            return same(shown(name), answer);
        }
        if (!run("page.focus(a[0])", name).asBoolean()) return false;
        if (answer.isEmpty()) b.key("Backspace", 8); else b.type(answer);
        Browser.pause(80);
        return shown(name).equals(answer) || phone(shown(name), answer);
    }

    private static boolean same(String a, String b) { return new HashSet<>(List.of(a.split("\n"))).equals(new HashSet<>(List.of(b.split("\n")))); }

    /** A phone box may add spaces or the country code as it is typed. */
    private static boolean phone(String shown, String answer) {
        String s = shown.replaceAll("\\D", ""), a = answer.replaceAll("\\D", "");
        return answer.matches("[+\\d ()-]{8,}") && s.endsWith(a.substring(Math.max(0, a.length() - 8)));
    }

    @Override public void resume(Path file) throws IOException {
        b.attach(site.equals("lever") ? "#resume-upload-input" : "[data-field-path='_systemfield_resume'] input[type=file]", file);
        for (int i = 0; i < 60; i++) { Browser.pause(i == 0 ? 1200 : 400); if (run("resting()").asBoolean()) return; }
    }

    @Override public List<String> missing() throws IOException { var out = new ArrayList<String>(); run("page.missing()").forEach(x -> out.add(x.asText())); return out; }
    @Override public boolean submit() throws IOException { return click(run("page.submit()")); }
    @Override public JsonNode result() throws IOException { return run("page.result()"); }
}
