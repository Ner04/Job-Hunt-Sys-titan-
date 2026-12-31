package app.jobhunt.jobs;

import app.jobhunt.common.Settings;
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

    public static boolean has(String word, String text) {
        return WORDS.computeIfAbsent(word.toLowerCase().strip(), w -> Pattern.compile("(?<!\\w)" + Pattern.quote(w) + "(?!\\w)"))
                .matcher(text.toLowerCase()).find();
    }

    public static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    public static String firstWord(String company) { return Matcher.norm(company).split(" ")[0]; }

    public static String key(String company, String title) {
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

    /** How much of what the listing asks for the person has: three parts skills, one part years. Null when it names fewer than three skills. */
    static Integer percent(int have, int asked, Integer years, double mine) {
        if (asked < 3) return null;
        double y = years == null ? 0.8 : years <= mine ? 1 : Math.max(0, 1 - (years - mine) / 3);
        return (int) Math.round(75.0 * have / asked + 25 * y);
    }

    static boolean wanted(String title, String place, Settings s) {
        return s.titleAllow().stream().anyMatch(w -> has(w, title)) && s.titleBlock().stream().noneMatch(w -> has(w, title)) && s.locations().stream().anyMatch(w -> has(w, place));
    }

    private static final Pattern PAY = Pattern.compile("(\\d{1,3}(?:\\.\\d)?)\\s*(?:LPA|lakhs?)?\\s*(?:-|–|—|to)\\s*(\\d{1,3}(?:\\.\\d)?)\\s*(?:LPA|lakhs?|lacs?)\\b", Pattern.CASE_INSENSITIVE);
    /** The yearly pay in lakhs when the listing states it, as "22 to 30 LPA". */
    static String pay(String text) {
        var m = PAY.matcher(text);
        return m.find() ? m.group(1) + " to " + m.group(2) + " LPA" : null;
    }

    private static final Pattern FEE = Pattern.compile("\\b(joining|registration|training|processing|security|refundable) (fee|deposit|charges?)\\b", Pattern.CASE_INSENSITIVE),
            OWN_MAIL = Pattern.compile("[\\w.+-]+@(gmail|yahoo|outlook|hotmail|rediffmail)\\.", Pattern.CASE_INSENSITIVE), CHAT = Pattern.compile("\\b(whatsapp|telegram)\\b.{0,40}\\d{8,}", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    /** What looks wrong with this listing, or null. */
    static String warning(String text) {
        var why = new java.util.ArrayList<String>();
        if (FEE.matcher(text).find()) why.add("mentions a fee or deposit");
        if (OWN_MAIL.matcher(text).find()) why.add("uses a personal email address");
        if (CHAT.matcher(text).find()) why.add("asks you to message a phone number");
        return why.isEmpty() ? null : "Be careful: it " + String.join(" and ", why) + ".";
    }

    static Verdict judge(Job job, Settings s, Set<String> applied) {
        String all = job.title() + " " + job.description();
        Integer years = minYears(job.description());
        int score = s.keywords().entrySet().stream().filter(e -> has(e.getKey(), all)).mapToInt(Map.Entry::getValue).sum();
        score += Companies.boost(job.company(), s);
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
