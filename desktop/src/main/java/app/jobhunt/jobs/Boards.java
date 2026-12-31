package app.jobhunt.jobs;

import app.jobhunt.common.Settings;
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

/** Reads the public job lists that companies publish through Greenhouse, Lever, Ashby, SmartRecruiters and Workday. */
public final class Boards {
    static final List<String> SOURCES = List.of("greenhouse", "lever", "ashby", "smartrecruiters");
    /** Job boards whose forms jobHunt can fill in. */
    public static final Set<String> CAN_FILL = Set.of("greenhouse", "lever", "ashby");
    /** The large boards give the text of one job at a time, so only this many that fit are opened in one search. */
    private static final int DETAILS = 60, PAGES = 10;

    /** total: how many the board has, which can be more than the ones worth reading. */
    record Listing(List<Job> jobs, int total) {}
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
    Listing fetch(String source, String board, Settings s) throws IOException, InterruptedException {
        if (source.equals("smartrecruiters")) return smart(board, s);
        if (source.equals("workday")) return workday(board, s);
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
            return new Listing(jobs, jobs.size());
        }
    }

    /** The answer, or null when there is no such page. */
    private JsonNode ask(String url, String body) throws IOException, InterruptedException {
        var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "jobhunt-desktop/1.0").header("Accept", "application/json");
        if (body != null) req.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() == 404 || res.statusCode() == 422) return null;
        if (res.statusCode() != 200) throw new IOException("The job board answered with error " + res.statusCode());
        return JSON.readTree(res.body());
    }

    private static String slug(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static boolean india(Settings s) { return s.locations().stream().anyMatch(l -> l.strip().equalsIgnoreCase("india")); }

    private Listing smart(String board, Settings s) throws IOException, InterruptedException {
        String base = (testBase != null ? testBase + "/smartrecruiters/" : "https://api.smartrecruiters.com/v1/companies/") + slug(board) + "/postings";
        var jobs = new ArrayList<Job>();
        int total = 0;
        for (int page = 0; page < PAGES; page++) {
            JsonNode r = ask(base + "?limit=100&offset=" + page * 100 + (india(s) ? "&country=in" : ""), null);
            if (r == null) return null;
            total = r.path("totalFound").asInt();
            for (JsonNode j : r.path("content")) {
                JsonNode l = j.path("location");
                String code = str(l, "country", ""), country = code.length() == 2 ? java.util.Locale.of("", code).getDisplayCountry(java.util.Locale.ENGLISH) : code;
                var places = new ArrayList<>(List.of(str(l, "city", ""), str(l, "region", ""), country, l.path("remote").asBoolean() ? "Remote" : ""));
                places.removeIf(String::isBlank);
                String title = str(j, "name", ""), place = String.join(", ", places), id = str(j, "id", "");
                if (id.isEmpty() || jobs.size() >= DETAILS || !Matcher.wanted(title, place, s)) continue;
                JsonNode full = ask(base + "/" + slug(id), null);
                if (full == null) continue;
                var text = new StringBuilder();
                for (String part : List.of("jobDescription", "qualifications", "additionalInformation")) text.append("<p>").append(str(full.path("jobAd").path("sections").path(part), "text", "")).append("</p>");
                jobs.add(new Job("smartrecruiters", board, id, str(j.path("company"), "name", board), title, place, "https://jobs.smartrecruiters.com/" + slug(board) + "/" + slug(id), text(text.toString()), day(str(j, "releasedDate", ""))));
                Thread.sleep(100);
            }
            if ((page + 1) * 100 >= total) break;
        }
        return new Listing(jobs, total);
    }

    /** board: "visa.wd5/Careers", which is the start of the address and the name of the site. */
    private Listing workday(String board, Settings s) throws IOException, InterruptedException {
        String host = board.replaceAll("/.*", ""), site = board.replaceAll(".*/", ""), tenant = host.replaceAll("\\..*", "");
        if (!board.matches("[\\w-]+\\.wd\\d+/[\\w-]+")) return null;
        String page = "https://" + host + ".myworkdayjobs.com/" + site, api = testBase != null ? testBase + "/workday/" + site : "https://" + host + ".myworkdayjobs.com/wday/cxs/" + tenant + "/" + site;
        var ask = JSON.createObjectNode().put("limit", 20).put("offset", 0).put("searchText", "");
        ask.putObject("appliedFacets");
        JsonNode r = ask(api + "/jobs", ask.toString());
        if (r == null) return null;
        int total = r.path("total").asInt();
        String[] facet = india(s) ? facet(r.path("facets"), null, "india") : null;
        ask.put("searchText", "engineer");
        if (facet != null) ask.putObject("appliedFacets").putArray(facet[0]).add(facet[1]);
        var jobs = new ArrayList<Job>();
        var seen = new java.util.HashSet<String>();
        for (int i = 0; i < PAGES * 2; i++) {
            r = ask(api + "/jobs", ask.put("offset", i * 20).toString());
            int fresh = 0;
            for (JsonNode j : r == null ? JSON.createArrayNode() : r.path("jobPostings")) {
                String path = str(j, "externalPath", ""), title = str(j, "title", ""), place = str(j, "locationsText", "");
                if (path.isEmpty() || !seen.add(path)) continue;
                fresh++;
                // "3 Locations" does not say where, but the country was part of the question.
                if (facet != null && !Matcher.has("india", place)) place += ", India";
                if (jobs.size() >= DETAILS || !Matcher.wanted(title, place, s)) continue;
                JsonNode full = ask(api + path, null);
                if (full == null) continue;
                full = full.path("jobPostingInfo");
                jobs.add(new Job("workday", board, path.replaceAll(".*/", ""), Character.toUpperCase(tenant.charAt(0)) + tenant.substring(1), title, place, page + path, text(str(full, "jobDescription", "")), day(str(full, "startDate", ""))));
                Thread.sleep(150);
            }
            if (fresh == 0) break;
        }
        return new Listing(jobs, Math.max(total, jobs.size()));
    }

    /** The filter whose value has this name, as {filter, value id}. Filters can sit inside each other. */
    private static String[] facet(JsonNode n, String filter, String name) {
        for (JsonNode f : n) {
            String here = f.hasNonNull("facetParameter") ? f.get("facetParameter").asText() : filter;
            if (here != null && f.hasNonNull("id") && f.path("descriptor").asText().equalsIgnoreCase(name)) return new String[] {here, f.get("id").asText()};
            var in = facet(f.path("values"), here, name);
            if (in != null) return in;
        }
        return null;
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
