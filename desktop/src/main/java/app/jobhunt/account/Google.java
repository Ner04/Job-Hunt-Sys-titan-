package app.jobhunt.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** "Continue with Google", for signing in and for connecting Gmail, using the flow Google sets out for desktop apps (own browser, PKCE, return to 127.0.0.1). */
public final class Google {
    public record Client(String id, String secret) {}
    public record Granted(String email, String refreshToken) {}
    /** Google has withdrawn the permission, or the person removed it. */
    public static final class Revoked extends IOException { Revoked() { super("Google no longer allows this connection"); } }

    /** attempt is null when connecting Gmail; when signing in, only the page that started it knows the value. */
    public record Waiting(String state, String verifier, Client client, long until, String attempt) {}
    public record Started(String url, String attempt) {}

    private static final String TEST = System.getenv("JOBHUNT_TEST_GOOGLE");
    private static final String TOKEN = TEST == null ? "https://oauth2.googleapis.com/token" : TEST + "/token";
    private static final String REVOKE = TEST == null ? "https://oauth2.googleapis.com/revoke" : TEST + "/revoke";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public final String back;
    private Waiting waiting;

    public Google(int port) { back = "http://127.0.0.1:" + port + "/oauth/google"; }

    public synchronized Started start(Client c, boolean signIn) {
        String state = random(), verifier = random();
        waiting = new Waiting(state, verifier, c, System.currentTimeMillis() + 600_000, signIn ? random() : null);
        var q = new LinkedHashMap<String, String>();
        q.put("client_id", c.id());
        q.put("redirect_uri", back);
        q.put("response_type", "code");
        // Reading over IMAP needs Gmail's full scope. The app itself only ever reads, and sends the report to the person.
        q.put("scope", signIn ? "openid email profile" : "openid email https://mail.google.com/");
        if (!signIn) q.put("access_type", "offline");
        q.put("prompt", signIn ? "select_account" : "consent");
        q.put("state", state);
        q.put("code_challenge", sha(verifier));
        q.put("code_challenge_method", "S256");
        return new Started((TEST == null ? "https://accounts.google.com/o/oauth2/v2/auth" : TEST + "/auth") + "?" + form(q), waiting.attempt);
    }

    /** The state value proves that this answer belongs to a sign-in started here. It works once. */
    public synchronized Waiting back(Map<String, String> query) {
        Waiting w = waiting;
        waiting = null;
        if (w == null || System.currentTimeMillis() > w.until || !MessageDigest.isEqual(w.state.getBytes(), query.getOrDefault("state", "").getBytes())) throw new IllegalArgumentException("That sign-in has expired. Go back to jobHunt and start again.");
        return w;
    }

    public Granted gmail(Waiting w, Map<String, String> query) throws IOException {
        if (query.containsKey("error")) throw new IllegalArgumentException("Google sign-in was cancelled.");
        JsonNode r = token(Map.of("grant_type", "authorization_code", "code", query.getOrDefault("code", ""), "redirect_uri", back, "code_verifier", w.verifier), w.client);
        if (!r.path("scope").asText().contains("https://mail.google.com/")) throw new IllegalArgumentException("Gmail access was not ticked. Start again and allow it, so that jobHunt can find replies.");
        // This came straight from Google over https, so its contents can be read without checking the signature again.
        String[] id = r.path("id_token").asText().split("\\.");
        String email = id.length == 3 ? JSON.readTree(Base64.getUrlDecoder().decode(id[1])).path("email").asText() : "";
        if (email.isBlank() || r.path("refresh_token").asText().isBlank()) throw new IOException("Google left out part of its answer. Start again.");
        return new Granted(email.toLowerCase(), r.path("refresh_token").asText());
    }

    public static String access(Client c, String refreshToken) throws IOException {
        return token(Map.of("grant_type", "refresh_token", "refresh_token", refreshToken), c).path("access_token").asText();
    }

    /** Cancels the permission at Google, so the key is worthless even if a copy exists. True when Google agreed. */
    public static boolean revoke(String refreshToken) {
        var req = HttpRequest.newBuilder(URI.create(REVOKE)).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form(Map.of("token", refreshToken)))).build();
        try { return HTTP.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() == 200; }
        catch (IOException e) { return false; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    private static JsonNode token(Map<String, String> fields, Client c) throws IOException {
        var all = new LinkedHashMap<>(fields);
        all.put("client_id", c.id());
        all.put("client_secret", c.secret());
        var req = HttpRequest.newBuilder(URI.create(TOKEN)).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form(all))).build();
        try {
            var r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode n = JSON.readTree(r.body());
            if (n.path("error").asText().equals("invalid_grant")) throw new Revoked();
            if (r.statusCode() != 200) throw new IOException("Google answered: " + n.path("error").asText(String.valueOf(r.statusCode())));
            return n;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
    }

    private static String form(Map<String, String> m) {
        return m.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
    }

    private static String random() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String sha(String s) {
        try { return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
