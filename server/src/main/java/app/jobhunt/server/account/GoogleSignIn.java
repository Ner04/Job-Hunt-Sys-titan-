package app.jobhunt.server.account;

import app.jobhunt.server.common.ApiError;
import app.jobhunt.server.common.Config;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finishes "Continue with Google". The app passes on the one-time code and this server swaps it with Google directly,
 * so the app cannot make up who signed in.
 */
public final class GoogleSignIn {
    /** owned: Google itself runs this mailbox, so its word on who holds the address can be trusted today. */
    record Who(String id, String email, String name, boolean owned) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Config config;
    private final String tokenUrl;

    public GoogleSignIn(Config config) {
        this.config = config;
        String test = System.getenv("JOBHUNT_TEST_GOOGLE");
        tokenUrl = test != null && test.startsWith("http://127.0.0.1:") ? test + "/token" : "https://oauth2.googleapis.com/token";
    }

    public Who check(String code, String verifier, String redirect) throws IOException, InterruptedException {
        if (config.googleId() == null || config.googleSecret() == null) throw new ApiError(400, "google", "Google sign-in is not set up yet. Use your email instead.");
        if (code.isBlank() || !redirect.matches("http://127\\.0\\.0\\.1:\\d{1,5}/oauth/google")) throw new ApiError(400, "google", "Google sign-in did not finish. Try again.");
        String form = Map.of("grant_type", "authorization_code", "code", code, "code_verifier", verifier, "redirect_uri", redirect, "client_id", config.googleId(), "client_secret", config.googleSecret())
                .entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        var r = http.send(HttpRequest.newBuilder(URI.create(tokenUrl)).timeout(Duration.ofSeconds(15)).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode answer = JSON.readTree(r.body());
        if (r.statusCode() != 200) {
            System.err.println("Google refused a sign-in: " + answer.path("error").asText(String.valueOf(r.statusCode())));
            throw new ApiError(400, "google", "Google did not accept that sign-in. Try again.");
        }
        return read(answer.path("id_token").asText(), config.googleId());
    }

    /** The token came straight from Google over https, so its signature needs no second check. Who it is for does. */
    static Who read(String idToken, String clientId) throws IOException {
        String[] p = idToken.split("\\.");
        JsonNode c = p.length == 3 ? JSON.readTree(Base64.getUrlDecoder().decode(p[1])) : JSON.createObjectNode();
        String email = c.path("email").asText().strip().toLowerCase();
        if (!clientId.equals(c.path("aud").asText()) || !Set.of("https://accounts.google.com", "accounts.google.com").contains(c.path("iss").asText())
                || c.path("exp").asLong() <= Instant.now().getEpochSecond() || c.path("sub").asText().isBlank() || email.isEmpty() || !c.path("email_verified").asBoolean())
            throw new ApiError(400, "google", "Google could not confirm your email address. Use your email instead.");
        return new Who(c.path("sub").asText(), email, c.path("name").asText(), email.endsWith("@gmail.com") || c.hasNonNull("hd"));
    }
}
