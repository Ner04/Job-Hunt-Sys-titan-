package app.jobhunt.applying.forms;

import app.jobhunt.common.Settings;
import app.jobhunt.jobs.Matcher;
import app.jobhunt.profile.Profile;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * One question on an application form, whoever made the form, and what the person would answer.
 * kind: text, long, one (choose one), many (choose any) or file.
 */
public record Question(String name, String label, boolean required, String kind, List<String> options) {
    private static Pattern p(String s) { return Pattern.compile("\\b(" + s + ")\\b", Pattern.CASE_INSENSITIVE); }

    private static final Pattern NOTICE = p("notice period"), MONEY = p("salary|ctc|compensation|pay expectation\\w*|expected pay|remuneration"), CURRENT = p("(current|present|existing)\\W+(\\w+\\W+){0,3}?(salary|ctc|compensation|remuneration)"), EXPECTED = p("(expected|desired|expecting)\\W+(\\w+\\W+){0,3}?(salary|ctc|compensation|remuneration|pay)|(salary|ctc|compensation|pay|remuneration) (expectation|requirement)s?"),
            PERSONAL = p("gender|sex|pronouns?|race|ethnic\\w*|hispanic|latin[oax]|veteran|disab\\w*|sexual orientation|lgbt\\w*|transgender|religion|caste|marital|date of birth|age|nationality|aadhaar|pan (number|card)|passport"),
            // These words point at one employer, so an answer given to another one must be looked at again.
            THIS_ONE = p("us|our|ours|we|here|this (role|company|position|job|team|opportunity)");

    private static final Pattern OPEN = p("why|describe|tell us|explain|motivat\\w*|interests? you|excites you|proud\\w*|what makes you|how (would|did|have|do) you");

    private static final Pattern CONSENT = p("acknowledge\\w*|consent\\w*|agree\\w*|certify|privacy (policy|notice|statement)|terms (and|&) conditions|terms of (use|service)");

    static boolean money(String label) { return MONEY.matcher(label).find(); }

    public static boolean personal(Question q) { return PERSONAL.matcher(q.label).find() || List.of("gender", "race", "hispanic_ethnicity", "veteran_status", "disability_status").contains(q.name); }

    /** Agreeing to someone's terms. Asked every time and never remembered, because each company's terms are its own. */
    public static boolean consent(Question q) { return CONSENT.matcher(q.label).find(); }

    /** Two questions with the same key get the same saved answer. Notice period and pay are asked in many wordings; anything else must match word for word. */
    public static String key(String label) {
        if (NOTICE.matcher(label).find()) return "notice period";
        // "Is the salary range fine for you?" is about money too, but an amount does not answer it.
        if (money(label) && EXPECTED.matcher(label).find()) return "expected salary";
        if (money(label) && CURRENT.matcher(label).find()) return "current salary";
        return Matcher.norm(label);
    }

    /** Must the person look at this answer even though one is saved? */
    public static boolean askAgain(Question q, Settings s) {
        return (s.askPay() && money(q.label)) || (s.askPersonal() && personal(q)) || consent(q) || (s.askLong() && q.kind.equals("long")) || THIS_ONE.matcher(q.label).find();
    }

    /** About one employer, so an answer written for another one does not fit. */
    public static boolean aboutThem(Question q) { return THIS_ONE.matcher(q.label).find(); }

    /** Needs a written answer rather than a fact, so a draft can help. Facts, pay and personal questions are left to the person. */
    public static boolean open(Question q) {
        if (personal(q) || money(q.label) || NOTICE.matcher(q.label).find()) return false;
        return q.kind.equals("long") || (q.kind.equals("text") && OPEN.matcher(q.label).find());
    }

    /** What the profile says, or null. Only for questions whose meaning is certain. */
    public static String fromProfile(Question q, Profile p) {
        String l = Matcher.norm(q.label), first = p.name().split(" ")[0], last = p.name().contains(" ") ? p.name().substring(p.name().lastIndexOf(' ') + 1) : "";
        String v = switch (q.name) {
            case "first_name" -> first;
            case "last_name" -> last;
            case "name" -> p.name();
            case "email" -> p.email();
            case "phone" -> p.phone();
            case "location" -> p.city();
            default -> null;
        };
        if (v == null && q.kind.equals("text")) {
            if (l.matches("(your )?(phone|mobile|contact)( number| no)?")) v = p.phone(); else if (l.matches("(your )?e ?mail( address| id)?")) v = p.email(); else
            if (l.matches("linkedin( (profile|url|link|profile url|profile link))*")) v = p.linkedin();
            else if (l.matches("github( (profile|url|link|profile url|profile link))*")) v = p.github();
            else if (l.matches("(personal )?(website|portfolio)( (or|and) (website|portfolio))?( (url|link))?")) v = p.portfolio();
            else if (l.matches("(your )?(full|legal|full legal) name")) v = p.name();
            else if (l.matches("(your |what is your )?(current city|current location|city|location city)")) v = p.city();
            else if (!p.work().isEmpty() && p.work().getFirst().here()) {
                if (l.matches("(your |what is your )?(current|present) (company|employer|company name|organi[sz]ation)")) v = p.work().getFirst().company();
                else if (l.matches("(your |what is your )?(current|present) ((job )?title|role|position|designation)")) v = p.work().getFirst().title();
            }
        }
        return v == null || v.isBlank() ? null : v;
    }

    /** An option that says exactly this, or null. A near match is not good enough to send to an employer. */
    public static String option(Question q, String answer) {
        String a = Matcher.norm(answer);
        return q.options.stream().filter(o -> Matcher.norm(o).equals(a)).findFirst().orElse(null);
    }

    /** Throws IllegalArgumentException, with a message for the screen, when this answer would not fit the question. */
    public static String fits(Question q, String answer) {
        String a = answer == null ? "" : answer.strip();
        if (a.isEmpty()) { if (q.required) throw new IllegalArgumentException("This question needs an answer."); return a; }
        if (a.length() > 5000) throw new IllegalArgumentException("That answer is too long.");
        if (q.kind.equals("one") && !q.options.isEmpty()) { a = option(q, a); if (a == null) throw new IllegalArgumentException("Choose one of the answers the form offers."); }
        if (q.kind.equals("many")) {
            var chosen = new ArrayList<String>();
            for (String x : a.split("\\s*\\n\\s*")) { String o = option(q, x); if (o == null) throw new IllegalArgumentException("Choose from the answers the form offers."); chosen.add(o); }
            a = String.join("\n", chosen);
        }
        return a;
    }

    /** A question short enough for one line of the log. */
    public static String brief(String s) { s = s.replaceAll("\\s+", " ").strip(); return s.length() > 90 ? s.substring(0, 87).strip() + "..." : s; }
}
