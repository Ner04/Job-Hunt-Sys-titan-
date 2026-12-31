package app.jobhunt.app;

import app.jobhunt.account.Account;
import app.jobhunt.account.Google;
import app.jobhunt.common.Settings;
import app.jobhunt.jobs.Companies;
import app.jobhunt.jobs.Finder;
import app.jobhunt.notification.Notifier;
import app.jobhunt.profile.Profile;
import app.jobhunt.profile.Resume;
import app.jobhunt.tracker.Applications;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Serves the dashboard to this computer only, and only to the browser that signed in. */
public final class Web {
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "woff2", "font/woff2", "svg", "image/svg+xml", "png", "image/png");
    private static final int MAX_BODY = 5_000_000;
    private static final String COOKIE = "jobhunt", DONE = "You can close this tab and go back to jobHunt.";
    private final ObjectMapper json = new ObjectMapper();
    private final Account account;
    private final Path data;
    private final Notifier notifier;
    private final Runnable quit;
    private final int port;
    private volatile Workspace work;
    private final Google google;
    private volatile JsonNode info, update;
    /** How the latest Google sign-in ended, kept until the page that started it asks. */
    private record SignIn(String attempt, com.fasterxml.jackson.databind.node.ObjectNode done, Account.Refused failed) {}
    private volatile SignIn signIn;

    Web(Account account, Path data, Notifier notifier, int port, Runnable quit) throws IOException, SQLException {
        this.account = account; this.data = data; this.notifier = notifier; this.port = port; this.quit = quit;
        google = new Google(port);
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        openWorkspace(); // searches and reminders carry on after a restart, before the window is even opened
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
        var renew = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r, "session"); t.setDaemon(true); return t; });
        renew.scheduleWithFixedDelay(() -> { info(); update = account.info("/v1/update"); }, 0, 60, TimeUnit.MINUTES);
        renew.scheduleWithFixedDelay(() -> { if (work != null && !account.renew()) close(); }, 1, 60, TimeUnit.MINUTES);
    }

    /** Settings that the account server shares. Asked for again until it answers. */
    private JsonNode info() {
        if (info == null || info.isEmpty()) info = account.info("/v1/config");
        return info;
    }

    private Google.Client googleClient() {
        JsonNode g = info().path("google");
        return g.hasNonNull("id") ? new Google.Client(g.get("id").asText(), g.get("secret").asText()) : null;
    }

    /** The newer version on offer, or null. Only https links are passed on. */
    private Map<String, Object> newer() {
        JsonNode u = update;
        if (u == null) return null;
        String os = System.getProperty("os.name").toLowerCase().contains("win") ? "windows" : System.getProperty("os.arch").equals("aarch64") ? "mac-arm" : "mac-intel", url = u.path(os).asText();
        if (!url.startsWith("https://") || !Main.isNewer(u.path("version").asText(), Main.VERSION)) return null;
        return Map.of("version", u.path("version").asText(), "url", url, "notes", u.path("notes").asText());
    }

    private synchronized void openWorkspace() throws IOException, SQLException {
        close();
        var user = account.user();
        if (user != null) work = new Workspace(data, user.id(), account, notifier, this::googleClient);
    }

    synchronized void close() {
        if (work != null) work.close();
        work = null;
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            Object out;
            int code = 200;
            try {
                if (!allowed(x)) { send(x, 403, Map.of("error", "Not allowed")); return; }
                String path = x.getRequestURI().getPath();
                if (path.equals("/oauth/google")) { googleBack(x); return; }
                if (path.equals("/")) { page(x, "index.html"); return; }
                if (path.matches("/assets/[\\w-][\\w.-]*")) { page(x, path.substring(1)); return; }
                out = api(x);
                if (out == null) { code = 404; out = Map.of("error", "Not found"); }
            } catch (Account.Refused e) {
                code = e.status; out = Map.of("error", e.getMessage(), "code", e.code);
            } catch (Applications.Duplicate e) {
                code = 409; out = Map.of("error", e.getMessage());
            } catch (JsonProcessingException e) {
                code = 400; out = Map.of("error", "The app sent something it should not have.");
            } catch (IllegalArgumentException e) {
                code = 400; out = Map.of("error", String.valueOf(e.getMessage()));
            } catch (Exception e) {
                e.printStackTrace();
                code = 500; out = Map.of("error", "Something went wrong. Details are in app.log.");
            }
            send(x, code, out);
        }
    }

    /** Any website can send requests to 127.0.0.1, so accept only our own page. */
    private boolean allowed(HttpExchange x) {
        String host = x.getRequestHeaders().getFirst("Host"), origin = x.getRequestHeaders().getFirst("Origin");
        if (!("127.0.0.1:" + port).equals(host)) return false;
        if (origin != null && !origin.equals("http://127.0.0.1:" + port)) return false;
        return x.getRequestMethod().equals("GET") || "1".equals(x.getRequestHeaders().getFirst("X-JobHunt"));
    }

    private Object api(HttpExchange x) throws Exception {
        String path = x.getRequestURI().getPath();
        var query = query(x.getRequestURI().getRawQuery());
        if (path.equals("/api/ping")) return Map.of("app", "jobhunt");
        if (path.startsWith("/api/auth/")) return auth(x, path.substring(10));
        Workspace w = work;
        if (w == null || !account.knows(cookie(x))) throw new Account.Refused(401, "signed_out", "Please sign in.");
        Stores store = w.store;
        Finder finder = w.finder;
        switch (x.getRequestMethod() + " " + path.replaceAll("\\d+", "#")) {
            case "GET /api/state": {
                var m = new LinkedHashMap<>(store.counts());
                m.put("progress", finder.progress());
                m.put("applying", w.applier.running());
                m.put("lastSearch", store.db.get("last_search"));
                m.put("statuses", Applications.STATUSES);
                m.put("channels", Applications.CHANNELS);
                m.put("gmail", w.gmail.status());
                m.put("user", account.user());
                m.put("setup", store.settings.needsSetup());
                m.put("profile", store.profiles.load() != null);
                m.put("version", Main.VERSION);
                m.put("update", newer());
                m.put("autostart", Autostart.possible() ? Autostart.on() : null);
                m.put("google", info != null && info.path("google").hasNonNull("id"));
                return m;
            }
            case "POST /api/autostart": Autostart.set(json.readTree(body(x)).path("on").asBoolean()); return Map.of("ok", true);
            case "GET /api/profile": { var m = new LinkedHashMap<String, Object>(); m.put("profile", store.profiles.load()); return m; }
            case "PUT /api/profile": store.profiles.save(json.readValue(body(x), Profile.class)); return Map.of("ok", true);
            case "POST /api/profile/check": json.readValue(body(x), Profile.class).checked(); return Map.of("ok", true);
            case "POST /api/resume": {
                byte[] file = bytes(x);
                var source = Resume.open(file);
                boolean pdf = file[0] == '%';
                // Kept beside the tracker, for this person only. Only the newest one is kept.
                Files.write(w.dir.resolve(pdf ? "resume.pdf" : "resume.docx"), file);
                Files.deleteIfExists(w.dir.resolve(pdf ? "resume.docx" : "resume.pdf"));
                store.db.put("resume_text", source.text());
                return Resume.read(source, YearMonth.now());
            }
            case "GET /api/export": return Map.of("csv", store.applications.exportCsv());
            case "GET /api/problem": return Map.of("details", Problem.details(data.resolve("app.log"), Main.VERSION));
            case "POST /api/problem": account.send("/v1/feedback", json.readTree(body(x))); return Map.of("ok", true);
            case "POST /api/gmail/google": {
                var c = googleClient();
                if (c == null) throw new IllegalArgumentException("Google sign-in is not available right now. Use an app password instead.");
                return Map.of("url", google.start(c, false).url());
            }
            case "GET /api/jobs": return store.jobs.list(query.getOrDefault("view", "matches"), query.getOrDefault("q", ""));
            case "GET /api/jobs/#": return store.applications.job(id(path));
            case "POST /api/jobs/#": {
                JsonNode b = json.readTree(body(x));
                store.applications.mark(id(path), b.path("status").asText(), b.hasNonNull("notes") ? b.get("notes").asText() : null, b.path("channel").asText(null), b.path("force").asBoolean());
                return store.applications.job(id(path));
            }
            case "POST /api/jobs": {
                Map<String, String> f = json.readValue(body(x), new TypeReference<>() {});
                return Map.of("id", store.applications.add(f, "true".equals(f.get("force"))));
            }
            case "POST /api/import": return store.applications.importCsv(body(x));
            case "POST /api/search": return Map.of("started", finder.search());
            case "GET /api/boards": {
                var list = store.jobs.boards();
                Settings s = store.settings.load();
                for (var b : list) { String name = b.get("name") == null ? String.valueOf(b.get("board")) : (String) b.get("name"); var c = Companies.of(name); if (b.get("name") != null && b.get("name").equals(b.get("board"))) b.remove("name"); if (c != null) { b.put("name", c.name()); b.put("type", c.type()); b.put("field", c.field()); } b.put("wanted", Companies.wanted(name, s)); }
                return list;
            }
            case "POST /api/boards": {
                JsonNode b = json.readTree(body(x));
                List<String> names = new ArrayList<>();
                if (b.path("starter").asBoolean()) {
                    try (var in = Web.class.getResourceAsStream("/companies.txt")) { names.addAll(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()); }
                } else b.path("names").forEach(n -> names.add(n.asText()));
                return Map.of("started", finder.addCompanies(names));
            }
            case "DELETE /api/boards": store.jobs.removeBoard(query.get("source"), query.get("board")); return Map.of("ok", true);
            case "GET /api/settings": return store.settings.load();
            case "PUT /api/settings": store.jobs.changeRules(json.readValue(body(x), Settings.class)); return store.settings.load();
            case "GET /api/apply": return w.applier.state();
            case "POST /api/apply/start": { JsonNode b = json.readTree(body(x)); w.applier.start(b.hasNonNull("job") ? b.get("job").asLong() : null); return w.applier.state(); }
            case "POST /api/apply/pause": w.applier.pause(true); return w.applier.state();
            case "POST /api/apply/resume": w.applier.pause(false); return w.applier.state();
            case "POST /api/apply/stop": w.applier.stop(); return w.applier.state();
            case "POST /api/apply/answer": { JsonNode b = json.readTree(body(x)); w.applier.answer(b.path("text").asText(), b.path("remember").asBoolean()); return w.applier.state(); }
            case "POST /api/apply/edit": { JsonNode b = json.readTree(body(x)); w.applier.edit(b.path("name").asText(), b.path("text").asText()); return w.applier.state(); }
            case "POST /api/apply/send": w.applier.decide(true); return w.applier.state();
            case "POST /api/apply/draft": w.applier.decide(false); return w.applier.state();
            case "POST /api/apply/continue": w.applier.carryOn(); return w.applier.state();
            case "GET /api/answers": return store.answers.all();
            case "POST /api/answers": { JsonNode b = json.readTree(body(x)); store.answers.save(b.path("q").asText(), b.path("a").asText()); return store.answers.all(); }
            case "DELETE /api/answers/#": store.answers.remove(id(path)); return store.answers.all();
            case "POST /api/prepare/#": store.applications.prepare(id(path), json.readTree(body(x)).toString()); return Map.of("ok", true);
            case "GET /api/today": {
                var m = new LinkedHashMap<String, Object>();
                m.put("activity", store.reports.activity(LocalDate.now().atStartOfDay().toString()));
                m.put("tasks", store.reminders.all());
                m.put("matches", store.jobs.list("matches", "").stream().filter(j -> !"long".equals(j.get("fit"))).limit(5).toList());
                return m;
            }
            case "GET /api/tasks": return store.reminders.all();
            case "POST /api/tasks": {
                JsonNode b = json.readTree(body(x));
                store.reminders.add(b.path("title").asText(), b.path("kind").asText("other"), b.path("due").asText(null), b.hasNonNull("job") ? b.get("job").asLong() : null);
                return store.reminders.all();
            }
            case "POST /api/tasks/#": {
                JsonNode b = json.readTree(body(x));
                store.reminders.change(id(path), b.has("done") ? b.get("done").asBoolean() : null, b.has("due"), b.path("due").asText(null));
                return store.reminders.all();
            }
            case "DELETE /api/tasks/#": store.reminders.remove(id(path)); return store.reminders.all();
            case "GET /api/inbox": return store.mail.inbox();
            case "POST /api/inbox": return Map.of("added", store.mail.addAll());
            case "POST /api/inbox/#": { JsonNode b = json.readTree(body(x)); store.mail.handle(id(path), b.path("action").asText(), b.path("title").asText(null)); return Map.of("ok", true); }
            case "POST /api/recruiters/search", "POST /api/recruiters/show", "POST /api/recruiters/wrong", "POST /api/recruiters/interest":
                return account.ask("/v1" + path.substring(4), json.readTree(body(x)));
            case "GET /api/resumes": return store.resumes.all();
            case "POST /api/resumes": store.resumes.add(query.get("name"), query.get("words"), bytes(x)); return store.resumes.all();
            case "PUT /api/resumes/#": { JsonNode b = json.readTree(body(x)); store.resumes.change(id(path), b.path("name").asText(), b.path("words").asText()); return store.resumes.all(); }
            case "DELETE /api/resumes/#": store.resumes.remove(id(path)); return store.resumes.all();
            case "POST /api/resumes/for/#": { JsonNode b = json.readTree(body(x)); store.resumes.choose(id(path), b.hasNonNull("resume") ? b.get("resume").asLong() : null); return Map.of("ok", true); }
            case "GET /api/likely": return store.insights.likely();
            case "GET /api/outreach": return store.outreach.all();
            case "POST /api/outreach/post": return store.outreach.post(json.readTree(body(x)).path("text").asText(), w.ai);
            case "POST /api/outreach/referral": return store.outreach.referral(json.readTree(body(x)), w.ai);
            case "POST /api/outreach/send": return store.outreach.send(json.readTree(body(x)), w.gmail);
            case "GET /api/ai": return w.ai.usage();
            case "POST /api/ai": w.ai.turn(json.readTree(body(x)).path("on").asBoolean()); return Map.of("ok", true);
            case "POST /api/ai/try": return w.ai.draft(json.readTree(body(x)).path("question").asText(), null);
            case "GET /api/insights": return store.insights.read();
            case "POST /api/gmail": { JsonNode b = json.readTree(body(x)); w.gmail.connect(b.path("email").asText(), b.path("password").asText()); return w.gmail.status(); }
            case "POST /api/gmail/sync": w.gmail.sync(); return w.gmail.status();
            case "DELETE /api/gmail": w.gmail.disconnect(); return w.gmail.status();
            case "DELETE /api/account": {
                JsonNode b = json.readTree(body(x));
                account.delete(b.path("password").asText());
                w.gmail.disconnect();
                close();
                try (var files = Files.walk(w.dir)) { for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p); }
                return Map.of("ok", true);
            }
            case "POST /api/quit": Thread.ofPlatform().start(() -> { try { Thread.sleep(300); } catch (InterruptedException ignored) { } quit.run(); }); return Map.of("ok", true);
            default: return null;
        }
    }

    /** Where Google sends the person back to. The one-time state checked in Google.back stands in for the cookie. */
    private void googleBack(HttpExchange x) throws IOException {
        boolean ok = false;
        String text;
        try {
            var query = query(x.getRequestURI().getRawQuery());
            var waiting = google.back(query);
            if (waiting.attempt() != null) {
                String problem = finishSignIn(waiting, query);
                write(x, 200, "text/html; charset=utf-8", problem == null ? message(true, "You are signed in", DONE) : message(false, "Not signed in", problem));
                return;
            }
            var granted = google.gmail(waiting, query);
            Workspace w = work;
            if (w == null) throw new IllegalArgumentException("Sign in to jobHunt first, then connect Gmail.");
            w.gmail.connect(granted);
            ok = true;
            text = DONE;
        } catch (IllegalArgumentException e) { text = e.getMessage(); }
        catch (IOException | SQLException e) { e.printStackTrace(); text = "Gmail could not be connected. Go back to jobHunt and try again."; }
        write(x, 200, "text/html; charset=utf-8", message(ok, ok ? "Gmail is connected" : "That did not work", text));
    }

    /** What the browser tab shows after Google sends the person back. Only fixed texts from this app are shown. */
    private static byte[] message(boolean ok, String title, String text) {
        return """
                <!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>jobHunt</title>
                <link rel="icon" href="/assets/icon.svg"><link rel="stylesheet" href="/assets/index.css">
                <main class="returned"><section class="card"><img src="/assets/icon.svg" alt="" width="56" height="56"><h1>%s</h1><p class="%s">%s</p></section></main></html>
                """.formatted(title, ok ? "soft" : "error", text).getBytes(StandardCharsets.UTF_8);
    }

    /** Null when it worked, otherwise what went wrong. */
    private String finishSignIn(Google.Waiting w, Map<String, String> query) {
        try {
            if (query.containsKey("error")) throw new Account.Refused(400, "google", "Google sign-in was cancelled.");
            signIn = new SignIn(w.attempt(), account.google(query.getOrDefault("code", ""), w.verifier(), google.back), null);
            openWorkspace();
            return null;
        } catch (Account.Refused e) { signIn = new SignIn(w.attempt(), null, e); return e.getMessage(); }
        catch (IOException | SQLException e) {
            e.printStackTrace();
            signIn = new SignIn(w.attempt(), null, new Account.Refused(500, "google", "Google sign-in did not finish. Try again."));
            return "Google sign-in did not finish. Go back to jobHunt and try again.";
        }
    }

    private Object auth(HttpExchange x, String step) throws Exception {
        if (x.getRequestMethod().equals("GET") && step.equals("info")) {
            var m = new LinkedHashMap<String, Object>();
            m.put("server", account.server());
            // On your own computer the button also shows before Google is set up, and explains what is missing.
            m.put("google", googleClient() != null || account.local());
            return m;
        }
        if (x.getRequestMethod().equals("GET") && step.equals("me")) {
            var m = new LinkedHashMap<String, Object>();
            m.put("user", work != null && account.knows(cookie(x)) ? account.user() : null);
            return m;
        }
        if (!x.getRequestMethod().equals("POST")) return null;
        if (step.equals("logout")) {
            if (!account.knows(cookie(x))) return Map.of("ok", true);
            close();
            account.signOut();
            setCookie(x, "", 0);
            return Map.of("ok", true);
        }
        if (step.equals("google")) {
            var c = googleClient();
            if (c == null) throw new IllegalArgumentException(account.local() ? "Google sign-in needs GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET in the .env file. The README shows how to get them." : "Google sign-in is not available right now. Use your email instead.");
            return google.start(c, true);
        }
        if (step.equals("google/wait")) {
            String attempt = json.readTree(body(x)).path("attempt").asText();
            synchronized (this) {
                SignIn s = signIn;
                if (s == null || !java.security.MessageDigest.isEqual(s.attempt.getBytes(), attempt.getBytes())) return Map.of("waiting", true);
                signIn = null;
                if (s.failed != null) throw s.failed;
                setCookie(x, s.done.remove("cookie").asText(), 30 * 24 * 3600);
                return s.done;
            }
        }
        var out = account.step(step, json.readTree(body(x)));
        if (out.has("cookie")) {
            setCookie(x, out.remove("cookie").asText(), 30 * 24 * 3600);
            openWorkspace();
        }
        return out;
    }

    private static void setCookie(HttpExchange x, String value, int seconds) {
        x.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + value + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + seconds);
    }

    private static String cookie(HttpExchange x) {
        String all = x.getRequestHeaders().getFirst("Cookie");
        if (all != null) for (String c : all.split(";\\s*")) if (c.startsWith(COOKIE + "=")) return c.substring(COOKIE.length() + 1);
        return null;
    }

    private static long id(String path) {
        try { return Long.parseLong(path.substring(path.lastIndexOf('/') + 1)); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Unknown job."); }
    }

    private static Map<String, String> query(String raw) {
        var m = new LinkedHashMap<String, String>();
        if (raw != null) for (String p : raw.split("&")) {
            String[] kv = p.split("=", 2);
            m.put(kv[0], kv.length < 2 ? "" : URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return m;
    }

    private static String body(HttpExchange x) throws IOException {
        return new String(bytes(x), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(HttpExchange x) throws IOException {
        byte[] b = x.getRequestBody().readNBytes(MAX_BODY + 1);
        if (b.length > MAX_BODY) throw new IllegalArgumentException("That is too large (5 MB at most).");
        return b;
    }

    private void page(HttpExchange x, String file) throws IOException {
        try (var in = Web.class.getResourceAsStream("/web/" + file)) {
            if (in == null) { send(x, 404, Map.of("error", "Not found")); return; }
            write(x, 200, TYPES.get(file.substring(file.lastIndexOf('.') + 1)), in.readAllBytes());
        }
    }

    private void send(HttpExchange x, int code, Object out) throws IOException {
        write(x, code, "application/json; charset=utf-8", json.writeValueAsBytes(out));
    }

    private void write(HttpExchange x, int code, String type, byte[] bytes) throws IOException {
        var h = x.getResponseHeaders();
        h.set("Content-Type", type);
        h.set("Cache-Control", "no-store");
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Content-Security-Policy", "default-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
        x.sendResponseHeaders(code, bytes.length);
        x.getResponseBody().write(bytes);
    }
}
