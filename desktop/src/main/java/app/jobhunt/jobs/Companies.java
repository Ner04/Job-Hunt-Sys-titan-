package app.jobhunt.jobs;

import app.jobhunt.common.Settings;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** What kind of company each one in the starter list is, so the ones a person prefers come first. Unknown companies are never hidden. */
public final class Companies {
    public record Company(String name, String type, String field) {}

    private static final Map<String, Company> KNOWN = new HashMap<>();
    static {
        try (var in = Companies.class.getResourceAsStream("/labels.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                String[] p = line.split("\\|");
                var c = new Company(p[1], p[2], p[3]);
                KNOWN.put(p[0], c);
                KNOWN.put(same(p[1]), c);
            }
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private static String same(String company) { return Matcher.norm(company).replace(" ", ""); }

    public static Company of(String company) { return KNOWN.get(same(company)); }

    public static boolean wanted(String company, Settings s) {
        String c = same(company), known = of(company) == null ? c : same(of(company).name());
        return s.wanted().stream().map(Companies::same).anyMatch(w -> !w.isEmpty() && (w.equals(c) || w.equals(known)));
    }

    /** Companies asked for by name come first, then those of the right kind. */
    static int boost(String company, Settings s) {
        var c = of(company);
        return (wanted(company, s) ? 100 : 0) + (c != null && s.types().contains(c.type()) ? 3 : 0) + (c != null && s.fields().contains(c.field()) ? 3 : 0);
    }
}
