package app.jobhunt.server.ai;

import app.jobhunt.server.common.ApiError;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Talks to the Claude API. The key stays on this server and is never sent to the app. */
public final class Claude {
    /** Dollars for a million tokens. Written down here, so check them when changing the model. */
    public record Price(double in, double out) {}
    private static final Map<String, Price> PRICES = Map.of("claude-haiku-5-5", new Price(0.10, 0.50), "claude-sonnet-5-6", new Price(2, 10));

    /** json is null when Claude stopped early. The tokens are paid for either way. */
    public record Reply(JsonNode json, long in, long out) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String url, key, model;

    public Claude(String url, String key, String model) {
        if (!PRICES.containsKey(model)) throw new IllegalStateException("AI_MODEL must be one of " + PRICES.keySet().stream().sorted().toList() + ".");
        this.url = url; this.key = key; this.model = model;
    }

    public boolean ready() { return key != null; }
    public String model() { return model; }
    public Price price() { return PRICES.get(model); }
    public double cost(long in, long out) { return (in * price().in + out * price().out) / 1e6; }

    /** Asks once and returns an object that follows the schema. */
    public Reply ask(String system, String text, Map<String, Object> schema) throws IOException {
        if (key == null) throw new ApiError(503, "ai_off", "Claude is not connected yet.");
        var body = Map.of("model", model, "max_tokens", 3000, "system", system,
                "messages", List.of(Map.of("role", "user", "content", text)),
                "output_config", Map.of("effort", "low", "format", Map.of("type", "json_schema", "schema", schema)));
        var req = HttpRequest.newBuilder(URI.create(url + "/v1/messages")).timeout(Duration.ofSeconds(50)).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + key).header("anthropic-version", "2026-10-21").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
        HttpResponse<String> r;
        try { r = http.send(req, HttpResponse.BodyHandlers.ofString()); }
        catch (IOException e) { throw new ApiError(503, "ai_busy", "Claude could not be reached. Try again soon."); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        if (r.statusCode() != 200) throw refused(r.statusCode(), r.body());
        JsonNode n = JSON.readTree(r.body()), u = n.path("usage");
        long in = u.path("input_tokens").asLong() + u.path("cache_creation_input_tokens").asLong() + u.path("cache_read_input_tokens").asLong(), out = u.path("output_tokens").asLong();
        JsonNode json = null;
        if (n.path("stop_reason").asText().equals("end_turn"))
            for (JsonNode c : n.path("content")) if (c.path("type").asText().equals("text")) try { json = JSON.readTree(c.path("text").asText()); } catch (IOException e) { json = null; }
        return new Reply(json, in, out);
    }

    private static ApiError refused(int status, String body) {
        String type = "", why = "";
        try { JsonNode e = JSON.readTree(body).path("error"); type = e.path("type").asText(); why = e.path("message").asText(); } catch (IOException ignored) { }
        // Never 401 here: to the app that would mean the person is signed out.
        if (status == 401 || status == 403) return new ApiError(503, "ai_key", "Claude did not accept the API key. Check CLAUDE_API_KEY in .env.");
        if (status == 402 || why.contains("credit balance")) return new ApiError(503, "ai_credit", "The Claude account has run out of credit.");
        if (status == 429 || status >= 500) return new ApiError(503, "ai_busy", "Claude is busy or at its limit. Try again soon.");
        System.err.println("Claude refused a request: " + status + " " + type + " " + why);
        return new ApiError(503, "ai", "Claude could not answer that. The server window has the reason.");
    }
}
