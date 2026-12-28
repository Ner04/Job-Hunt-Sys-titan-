package app.jobhunt.jobs;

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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads the public job lists that companies publish through Greenhouse, Lever and Ashby. */
public final class Boards {
    static final List<String> SOURCES = List.of("greenhouse", "lever", "ashby");
    /** Job boards whose forms jobHunt can fill in. */
    public static final Set<String> CAN_FILL = Set.of("greenhouse");
    private static final Map<String, String> URLS = Map.of(
            "greenhouse", "https://boards-api.greenhouse.io/v1/boards/%s/jobs?content=true",
            "lever", "https://api.lever.co/v0/postings/%s?mode=json",
            "ashby", "https://api.ashbyhq.com/posting-api/job-board/%s");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern NUMERIC = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final String testBase = System.getenv("JOBHUNT_TEST_BASE");

    /** Jobs on the board, or null when the board does not exist. */
    List<Job> fetch(String source, String board) throws IOException, InterruptedException {
        String slug = URLEncoder.encode(board, StandardCharsets.UTF_8).replace("+", "%20");
        String url = testBase != null ? testBase + "/" + source + "/" + slug : URLS.get(source).formatted(slug);
        var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "jobhunt-desktop/1.0").build();
        var res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = res.body()) {
            if (res.statusCode() == 404) return null;
            if (res.statusCode() != 200) throw new IOException("The job board answered with error " + res.statusCode());
            JsonNode root = JSON.readTree(body);
            var jobs = new ArrayList<Job>();
            for (JsonNode j : root.isArray() ? root : root.path("jobs")) {
                Job job = switch (source) {
                    case "greenhouse" -> greenhouse(board, j);
                    case "lever" -> lever(board, j);
                    default -> ashby(board, j);
                };
                if (job != null && !job.extId().isBlank() && !job.title().isBlank()) jobs.add(job);
            }
            return jobs;
        }
    }

    private static Job greenhouse(String board, JsonNode j) {
        return new Job("greenhouse", board, j.path("id").asText(), str(j, "company_name", board), str(j, "title", ""),
                str(j.path("location"), "name", ""), str(j, "absolute_url", ""), text(str(j, "content", "")), day(str(j, "first_published", "")));
    }

    private static Job lever(String board, JsonNode j) {
        var places = new ArrayList<String>();
        JsonNode cat = j.path("categories");
        cat.path("allLocations").forEach(x -> places.add(x.asText()));
        if (places.isEmpty() && !str(cat, "location", "").isBlank()) places.add(str(cat, "location", ""));
        if ("IN".equals(str(j, "country", ""))) places.add("India");
        var body = new StringBuilder(str(j, "descriptionPlain", ""));
        j.path("lists").forEach(l -> body.append("<p>").append(str(l, "text", "")).append("</p>").append(str(l, "content", "")));
        body.append("<p>").append(str(j, "additionalPlain", ""));
        long ms = j.path("createdAt").asLong();
        return new Job("lever", board, str(j, "id", ""), board, str(j, "text", ""), String.join("; ", places), str(j, "hostedUrl", ""),
                text(body.toString()), ms == 0 ? "" : Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString());
    }

    private static Job ashby(String board, JsonNode j) {
        if (j.path("isListed").isBoolean() && !j.path("isListed").asBoolean()) return null;
        var places = new ArrayList<String>();
        places.add(str(j, "location", ""));
        j.path("secondaryLocations").forEach(x -> places.add(str(x, "location", "")));
        places.add(str(j.path("address").path("postalAddress"), "addressCountry", ""));
        places.removeIf(String::isBlank);
        String url = str(j, "jobUrl", "");
        return new Job("ashby", board, str(j, "id", url.replaceAll("/+$", "").replaceAll(".*/", "")), board, str(j, "title", ""),
                String.join("; ", places), url, text(str(j, "descriptionPlain", "")), day(str(j, "publishedAt", "")));
    }

    private static String str(JsonNode n, String field, String otherwise) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() ? otherwise : v.asText();
    }

    private static String day(String iso) {
        return iso.length() >= 10 ? iso.substring(0, 10) : "";
    }

    /** Greenhouse sends HTML that has itself been escaped, so unescape, drop the tags, and unescape again. */
    public static String text(String s) {
        s = unescape(s).replaceAll("(?i)<li[^>]*>", "\n• ").replaceAll("(?i)<(br|/p|/div|/h\\d|/ul|/ol)[^>]*>", "\n").replaceAll("<[^>]+>", " ");
        return unescape(s).replaceAll("[ \\t\\x0B\\f\\r\\u00a0]+", " ").replaceAll(" ?\\n[ \\n]*", "\n").strip();
    }

    private static String unescape(String s) {
        s = NUMERIC.matcher(s).replaceAll(m -> {
            int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            return Character.isValidCodePoint(cp) ? java.util.regex.Matcher.quoteReplacement(Character.toString(cp)) : "";
        });
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ")
                .replace("&ndash;", "–").replace("&mdash;", "—").replace("&rsquo;", "’").replace("&bull;", "•").replace("&amp;", "&");
    }
}
