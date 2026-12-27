package app.jobhunt;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Decides whether a job is worth showing, and says why when it is not. */
public final class Matcher {
    public record Verdict(String status, String reason, Integer minYears, int score) {}

    private static final Pattern YEARS = Pattern.compile(
            "(\\d{1,2})(?:\\.\\d)?\\s*(?:\\+|(?:\\s*(?:-|–|—|to)\\s*)\\d{1,2}\\s*\\+?)?\\s*(?:years?|yrs?)", Pattern.CASE_INSENSITIVE);
    private static final Map<String, Pattern> WORDS = new ConcurrentHashMap<>();

    static boolean has(String word, String text) {
        return WORDS.computeIfAbsent(word.toLowerCase().strip(), w -> Pattern.compile("(?<!\\w)" + Pattern.quote(w) + "(?!\\w)"))
                .matcher(text.toLowerCase()).find();
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    static String key(String company, String title) {
        return norm(company) + "|" + norm(title);
    }

    /** Highest lower bound asked for near the word "experience", or null when none is stated. */
    static Integer minYears(String text) {
        Integer best = null;
        var m = YEARS.matcher(text);
        while (m.find()) {
            String near = text.substring(Math.max(0, m.start() - 60), Math.min(text.length(), m.end() + 80)).toLowerCase();
            int n = Integer.parseInt(m.group(1));
            if (n <= 15 && near.contains("experience") && !near.contains("combined") && (best == null || n > best)) best = n;
        }
        return best;
    }

    /** An honest guess at the chances, from the years asked for and the level in the title. */
    static String fit(String title, Integer years, double mine) {
        boolean lead = has("lead", title) || has("staff", title) || has("principal", title);
        if (years != null && years > mine + 2) return "long";
        if (lead || (years != null && years > mine + 0.5)) return "stretch";
        return years == null ? "unknown" : "good";
    }

    static Verdict judge(Job job, Settings s, Set<String> applied) {
        String all = job.title() + " " + job.description();
        Integer years = minYears(job.description());
        int score = s.keywords().entrySet().stream().filter(e -> has(e.getKey(), all)).mapToInt(Map.Entry::getValue).sum();
        String blocked = s.titleBlock().stream().filter(w -> has(w, job.title())).findFirst().orElse(null);
        String why;
        if (applied.contains(key(job.company(), job.title()))) why = "Already applied to this company and title";
        else if (s.titleAllow().stream().noneMatch(w -> has(w, job.title()))) why = "Title is not one you look for";
        else if (blocked != null) why = "Title contains \"" + blocked + "\"";
        else if (s.locations().stream().noneMatch(w -> has(w, job.location()))) why = "Outside your locations";
        else if (years != null && years > s.maxYears()) why = "Asks for " + years + "+ years";
        else return new Verdict("new", "", years, score);
        return new Verdict("skipped", why, years, score);
    }
}
