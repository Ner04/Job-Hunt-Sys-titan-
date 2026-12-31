package app.jobhunt.server;

import app.jobhunt.server.account.Accounts;
import app.jobhunt.server.account.GoogleSignIn;
import app.jobhunt.server.account.Keys;
import app.jobhunt.server.ai.Ai;
import app.jobhunt.server.ai.Claude;
import app.jobhunt.server.common.ApiError;
import app.jobhunt.server.common.Config;
import app.jobhunt.server.notification.Mailer;
import app.jobhunt.server.recruiters.Recruiters;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** The account server. The desktop app is its only caller, so no browser access (CORS) is offered. */
public final class Main {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Config config;
    private final Keys keys;
    private final Accounts accounts;
    private final Recruiters recruiters;
    private final GoogleSignIn google;
    private final Ai ai;
    private final Mailer mailer;

    private Main(Config config) throws Exception {
        this.config = config;
        Files.createDirectories(config.data());
        keys = new Keys(config.data());
        var mailer = new Mailer(config);
        accounts = new Accounts(config.data().resolve("accounts.db"), keys, mailer);
        this.mailer = mailer;
        recruiters = new Recruiters(config.data().resolve("recruiters.db"), keys);
        google = new GoogleSignIn(config);
        ai = new Ai(config.data().resolve("ai.db"), new Claude(config.claudeUrl(), config.claudeKey(), config.aiModel()), config.aiUses(), config.aiBudget(), config.dollar());
    }

    public static void main(String[] args) throws Exception {
        var config = Config.load(System.getenv());
        if (args.length > 0) {
            // A typo in DATA_DIR must not quietly start an empty set of databases.
            if (!Files.exists(config.data().resolve("accounts.db"))) throw new IllegalStateException("No server data in " + config.data().toAbsolutePath() + ". Run this from the project folder, or set DATA_DIR.");
            System.exit(new Main(config).command(args));
        }
        var app = new Main(config);
        var http = HttpServer.create(new InetSocketAddress(config.host(), config.port()), 0);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.createContext("/", app::handle);
        http.start();
        var daily = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r, "backup"); t.setDaemon(true); return t; });
        daily.scheduleWithFixedDelay(() -> {
            try { app.accounts.backup(config.data().resolve("backups")); app.recruiters.backup(config.data().resolve("backups")); app.ai.backup(config.data().resolve("backups")); } catch (Exception e) { e.printStackTrace(); }
        }, 1, 60, TimeUnit.MINUTES);
        System.out.println("Account server ready on http://" + config.host() + ":" + config.port()
                + (config.devMode() ? "\nEmail is not set up yet, so sign-up codes will appear in this window." : "")
                + (config.claudeKey() == null ? "\nClaude is not connected. Add CLAUDE_API_KEY to .env to use AI drafts." : "\nClaude is connected, using " + config.aiModel() + "."));
        Thread.startVirtualThread(app.mailer::check);
    }

    private static final String HELP = """
            recruiters import FILE.csv    Add or update contacts
            recruiters plan EMAIL DAYS    Give an account the Recruiter plan (0 days ends it)
            recruiters remove EMAIL       Take a recruiter out for good
            recruiters report             Counts, people waiting for the plan, wrong addresses
            ai report                     Tokens used and what they cost, for everyone together""";

    /** The owner's commands. They work while the server is running. */
    private int command(String[] a) throws Exception {
        try {
            switch (a[0] + " " + (a.length > 1 ? a[1] : "") + " " + a.length) {
                case "recruiters import 3" -> {
                    var problems = recruiters.load(Files.readString(Path.of(a[2])));
                    problems.forEach(System.out::println);
                    System.out.println(problems.isEmpty() ? "Every row was added." : problems.size() + " rows were left out. The rest were added.");
                }
                case "recruiters plan 4" -> {
                    String id = accounts.idOf(a[2]);
                    if (id == null) throw new IllegalArgumentException("No account uses " + a[2]);
                    int days = Integer.parseInt(a[3]);
                    recruiters.grant(id, days);
                    System.out.println(days <= 0 ? "The plan has ended for " + a[2] : a[2] + " has the Recruiter plan for " + days + " days.");
                }
                case "recruiters remove 3" -> System.out.println(recruiters.remove(a[2]) ? "Removed, and blocked from later imports." : "Not in the list. Blocked from later imports.");
                case "recruiters report 2" -> {
                    var s = recruiters.summary();
                    System.out.println(s.get("contacts") + " contacts at " + s.get("companies") + " companies\n" + s.get("plans") + " active plans");
                    for (Object id : (java.util.List<?>) s.get("waiting")) System.out.println("Wants the plan: " + accounts.me((String) id).get("email"));
                    for (Object e : (java.util.List<?>) s.get("wrong")) System.out.println("Reported wrong and hidden: " + e);
                }
                case "ai report 2" -> ai.report().forEach(System.out::println);
                default -> { System.out.println(HELP); return 1; }
            }
            return 0;
        } catch (NumberFormatException e) { System.out.println("DAYS must be a number."); }
        catch (java.nio.file.NoSuchFileException e) { System.out.println("There is no file called " + e.getMessage()); }
        catch (java.nio.charset.CharacterCodingException e) { System.out.println("Save the file as CSV UTF-8 and try again."); }
        catch (IllegalArgumentException | ApiError e) { System.out.println(e.getMessage()); }
        return 1;
    }

    private Object route(HttpExchange x) throws Exception {
        String ip = ip(x);
        switch (x.getRequestMethod() + " " + x.getRequestURI().getPath()) {
            case "GET /health": accounts.check(); recruiters.check(); ai.check(); return Map.of("ok", true);
            case "GET /v1/config": {
                var m = new LinkedHashMap<String, Object>();
                m.put("support", config.support());
                // Google does not treat a desktop app's "secret" as secret: it ships inside every such app.
                m.put("google", config.googleId() == null || config.googleSecret() == null ? null : Map.of("id", config.googleId(), "secret", config.googleSecret()));
                return m;
            }
            case "GET /v1/update": {
                Path f = config.data().resolve("release.json");
                return Files.exists(f) ? JSON.readTree(Files.readString(f)) : Map.of();
            }
            case "POST /v1/feedback": { String u = user(x); var b = body(x); return accounts.feedback(u, str(b, "message"), str(b, "details"), config.support()); }
            case "GET /v1/jwks": return keys.jwks();
            case "GET /v1/me": return accounts.me(user(x));
            case "DELETE /v1/me": { String u = user(x); var done = accounts.delete(u, str(body(x), "password"), ip); recruiters.forget(u); ai.forget(u); return done; }
            case "POST /v1/ai/usage": { String u = member(x); return ai.usage(u, str(body(x), "zone")); }
            case "POST /v1/ai/post": { String u = member(x); return ai.post(u, body(x)); }
            case "POST /v1/ai/referral": { String u = member(x); return ai.referral(u, body(x)); }
            case "POST /v1/ai/answer": { String u = member(x); return ai.answer(u, body(x)); }
            case "POST /v1/recruiters/search": { String u = member(x); return recruiters.search(u, str(body(x), "q")); }
            case "POST /v1/recruiters/show": { String u = member(x); return recruiters.show(u, body(x).path("id").asLong()); }
            case "POST /v1/recruiters/wrong": { String u = member(x); return recruiters.wrong(u, body(x).path("id").asLong()); }
            case "POST /v1/recruiters/interest": return recruiters.interested(member(x));
            case "POST /v1/register": { var b = body(x); return accounts.register(str(b, "name"), str(b, "email"), str(b, "password"), ip); }
            case "POST /v1/verify": { var b = body(x); return accounts.verify(str(b, "ticket"), str(b, "code")); }
            case "POST /v1/resend": return accounts.resend(str(body(x), "ticket"), ip);
            case "POST /v1/login": { var b = body(x); return accounts.login(str(b, "email"), str(b, "password"), ip); }
            case "POST /v1/google": { accounts.limitGoogle(ip); var b = body(x); return accounts.google(google.check(str(b, "code"), str(b, "verifier"), str(b, "redirect"))); }
            case "POST /v1/refresh": return accounts.refresh(str(body(x), "refresh"));
            case "POST /v1/logout": return accounts.logout(str(body(x), "refresh"));
            case "POST /v1/forgot": return accounts.forgot(str(body(x), "email"), ip);
            case "POST /v1/reset": { var b = body(x); return accounts.reset(str(b, "ticket"), str(b, "code"), str(b, "password")); }
            default: throw new ApiError(404, "not_found", "Not found");
        }
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            String path = x.getRequestURI().getPath();
            if (x.getRequestMethod().equals("GET") && (path.equals("/privacy") || path.equals("/terms"))) { page(x, path.substring(1)); return; }
            int code = 200;
            Object out;
            try { out = route(x); }
            catch (ApiError e) { code = e.status; out = Map.of("code", e.code, "error", e.getMessage()); }
            catch (JsonProcessingException e) { code = 400; out = Map.of("code", "json", "error", "Bad request"); }
            catch (Exception e) { e.printStackTrace(); code = 500; out = Map.of("code", "server", "error", "Something went wrong on our side. Try again soon."); }
            byte[] bytes = JSON.writeValueAsBytes(out);
            var h = x.getResponseHeaders();
            h.set("Content-Type", "application/json; charset=utf-8");
            h.set("Cache-Control", "no-store");
            h.set("X-Content-Type-Options", "nosniff");
            x.sendResponseHeaders(code, bytes.length);
            x.getResponseBody().write(bytes);
        }
    }

    private void page(HttpExchange x, String name) throws IOException {
        byte[] bytes;
        try (var in = Main.class.getResourceAsStream("/" + name + ".html")) {
            bytes = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("{{business}}", escape(config.business())).replace("{{support}}", escape(config.support() == null ? "(support email not set)" : config.support())).getBytes(StandardCharsets.UTF_8);
        }
        var h = x.getResponseHeaders();
        h.set("Content-Type", "text/html; charset=utf-8");
        h.set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'");
        h.set("X-Content-Type-Options", "nosniff");
        x.sendResponseHeaders(200, bytes.length);
        x.getResponseBody().write(bytes);
    }

    private static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;"); }

    private String user(HttpExchange x) {
        String a = x.getRequestHeaders().getFirst("Authorization");
        if (a == null || !a.startsWith("Bearer ")) throw new ApiError(401, "signed_out", "Please sign in again.");
        return keys.userOf(a.substring(7));
    }

    /** Like user, but also refuses a token that outlived its deleted account. */
    private String member(HttpExchange x) throws Exception { return (String) accounts.me(user(x)).get("id"); }

    private String ip(HttpExchange x) {
        String via = x.getRequestHeaders().getFirst("X-Forwarded-For");
        // Only the last hop, added by our own proxy, can be trusted.
        if (config.trustProxy() && via != null) return via.substring(via.lastIndexOf(',') + 1).strip();
        return x.getRemoteAddress().getAddress().getHostAddress();
    }

    private static JsonNode body(HttpExchange x) throws IOException {
        byte[] b = x.getRequestBody().readNBytes(100_001);
        if (b.length > 100_000) throw new ApiError(413, "too_large", "That is too large.");
        JsonNode n = JSON.readTree(b);
        if (n == null || !n.isObject()) throw new ApiError(400, "json", "Bad request");
        return n;
    }

    private static String str(JsonNode n, String field) { return n.path(field).isTextual() ? n.get(field).asText() : ""; }
}
