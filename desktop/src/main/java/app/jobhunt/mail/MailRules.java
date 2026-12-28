package app.jobhunt.mail;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Reads a job-search email the way a careful person would: what is it, who sent it, and is there a deadline? */
final class MailRules {
    record Mail(String name, String addr, String subject, String body, boolean reply, boolean bulk, LocalDateTime at) {}
    /** kind: applied, linkedin, reply, assessment, interview, offer, rejected, unfinished or check (perhaps marketing). */
    record Found(String kind, String who, String title, String channel, boolean reply, int count, LocalDateTime due) {}

    private static Pattern p(String s) { return Pattern.compile(s, Pattern.CASE_INSENSITIVE); }

    private static final Pattern REJECTED = p("(decided|chosen|decision) (not to|to not) (proceed|move|progress|continue)|not (be )?(moving|proceeding|move|proceed|progressing) (forward|ahead|further)"
            + "|(proceed|move|moving|moved) (forward |ahead )?with other (candidates|applicants)|pursue other (candidates|applicants)|not (been )?(selected|shortlisted)|regret to inform"
            + "|no longer (being considered|under consideration)|(position|role) has been filled");
    private static final Pattern OFFER = p("(pleased|happy|delighted|excited) to (extend|offer you)|(your|attached) offer letter");
    private static final Pattern ASSESSMENT = p("(complete|take|attempt|start|finish) (the|your|an|a|this|our) (\\S+ ){0,3}(assessment|test|challenge)\\b|invit\\w+ you (to|for) (\\S+ ){0,6}(assessment|test|challenge)\\b"
            + "|(assessment|test|challenge) (test )?(link|invitation|invite)\\b|(hackerrank|codility|hackerearth) (test|invit)");
    private static final Pattern INTERVIEW = p("invit\\w+ you (to|for) (\\S+ ){0,6}(interview|next (step|round)|call|discussion|conversation)\\b|(schedule|book|arrange|set up) (a|an|your|the) (\\S+ ){0,4}(interview|call|chat|conversation)\\b"
            + "|interview (is |has been )?(scheduled|confirmed|confirmation|invitation|invite)|you have been shortlisted|(share|confirm|send) (me |us )?your availability");
    private static final Pattern UNFINISHED = p("complete your application|application link expires|finish (your|the) application");
    private static final Pattern RECEIVED = p("received your application|thank(s| you) for (applying|your application|submitting your application)|application (was |has been )?(received|submitted)");
    private static final Pattern JOB = p("\\b(role|position|job|careers?|recruit\\w*|talent|hiring|engineer|developer|candidate|resume|cv|notice period|ctc|sde|applying|application (to|at|for))\\b");
    private static final Pattern ROBOT = p("no[-_.]?reply|do[-_.]?not[-_.]?reply|notification|mailer|automated");
    private static final Pattern CONDITIONAL = p("\\b(if|should) (you|your|there|we|selected|shortlisted)\\b");
    private static final Pattern COMPANY = p("(?:appl(?:ying|ied|ication) (?:to|at|for a role at)|(?:sent|position|role) (?:to|at)|\\bat) ([A-Z0-9][\\w&.\\- ]*?)(?: Careers)?\\s*(?:[!|,:(]|$)");
    private static final Pattern SENT_TO = p("your application was sent to (.+)");

    /** Worth downloading the whole message for? Decided from the headers alone. */
    static boolean worthReading(String addr, String subject, boolean bulk, String self, List<String> ignore) {
        String a = addr.toLowerCase(Locale.ROOT), dom = a.substring(a.indexOf('@') + 1);
        if (a.equals(self.toLowerCase(Locale.ROOT)) || ignore.stream().anyMatch(d -> a.equals(d) || dom.equals(d) || dom.endsWith("." + d))) return false;
        if (dom.endsWith("linkedin.com")) return a.startsWith("messaging-digest") || a.contains("hit-reply") || p("your (application|update)").matcher(subject).find();
        if (dom.endsWith("naukri.com")) return p("you applied").matcher(subject).find();
        return !bulk || JOB.matcher(subject).find() || p("interview|assessment|application|offer").matcher(subject).find();
    }

    static Found read(Mail m) {
        String addr = m.addr().toLowerCase(Locale.ROOT), dom = addr.substring(addr.indexOf('@') + 1), subject = m.subject().replaceAll("\\s+", " ").strip();
        if (dom.endsWith("linkedin.com")) {
            String name = m.name().replaceAll(" via LinkedIn$", "");
            if (addr.startsWith("messaging-digest")) {
                var n = p("(\\d+) new messages?").matcher(m.body());
                return new Found("linkedin", name, "", "linkedin", false, n.find() ? Integer.parseInt(n.group(1)) : 1, null);
            }
            if (addr.contains("hit-reply")) return new Found("linkedin", name, subject, "linkedin", false, 1, null);
            var sent = SENT_TO.matcher(subject);
            if (sent.find()) { String who = sent.group(1).strip(); return new Found("applied", who, titleAbove(m.body(), who), "linkedin", false, 1, null); }
        }
        if (dom.endsWith("naukri.com")) {
            var n = p("you applied (?:for|to) (\\d+) jobs?").matcher(subject);
            return n.find() ? new Found("applied", "Naukri", "", "naukri", false, Integer.parseInt(n.group(1)), null) : null;
        }
        if (!JOB.matcher(subject + " " + m.body()).find()) return null;
        String text = subject + " . " + ownWords(m.body());
        boolean reply = m.reply() && !m.bulk() && !ROBOT.matcher(addr).find();
        String who = reply ? (m.name().isBlank() ? addr : m.name()) + " (" + dom + ")" : company(subject, m.name(), dom);
        String kind = REJECTED.matcher(text).find() ? "rejected" : OFFER.matcher(text).find() ? "offer" : ASSESSMENT.matcher(text).find() ? "assessment"
                : INTERVIEW.matcher(text).find() ? "interview" : UNFINISHED.matcher(text).find() ? "unfinished" : RECEIVED.matcher(text).find() ? "applied" : reply ? "reply" : null;
        if (kind == null) return null;
        // Newsletters also say "schedule a call", so these are shown separately and never counted.
        if (m.bulk() && List.of("offer", "assessment", "interview").contains(kind)) kind = "check";
        boolean dated = List.of("offer", "assessment", "interview", "unfinished").contains(kind);
        return new Found(kind, who, kind.equals("applied") ? role(m.body()) : "", reply ? "email" : "company", reply, 1, dated ? deadline(text, m.at()) : null);
    }

    private static final Pattern ROLE = Pattern.compile("\\b(?:for|to) (?:the|our) ([A-Z][\\w ,/&()+.#-]{2,70}?) (?:role|position|job)\\b");

    private static String role(String body) {
        var m = ROLE.matcher(body.replaceAll("\\s+", " "));
        return m.find() ? m.group(1).strip() : "";
    }

    /** LinkedIn puts the job title on the line above the company name. */
    private static String titleAbove(String body, String company) {
        var lines = body.lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        for (int i = 1; i < lines.size(); i++)
            if ((lines.get(i).equalsIgnoreCase(company) || lines.get(i).toLowerCase().startsWith(company.toLowerCase() + " ·")) && lines.get(i - 1).length() < 120 && !lines.get(i - 1).toLowerCase().contains("application")) return lines.get(i - 1);
        return "";
    }

    private static String company(String subject, String name, String dom) {
        var m = COMPANY.matcher(subject);
        if (m.find()) return m.group(1).strip();
        String n = name.replaceAll("(?i)\\b(careers?|recruiting|talent|hiring|team|no-?reply|jobs)\\b", "").replaceAll("\\s+", " ").replaceAll("^[ \\-|]+|[ \\-|]+$", "");
        if (!n.isBlank()) return n;
        String[] d = dom.split("\\.");
        String s = d[Math.max(0, d.length - 2)];
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Drops the quoted earlier email, and "if you match, we will interview you" sentences, which are not invitations. */
    static String ownWords(String s) {
        s = ("\n" + s.replace("\r", "")).split("\nOn [^\n]{5,120}(\n[^\n]{0,80})?wrote:")[0];
        s = String.join("\n", s.lines().filter(l -> !l.startsWith(">")).toList()).replaceAll("\\n\\s*\\n", " . ").replaceAll("\\s+", " ").replace('’', '\'');
        return String.join(" . ", java.util.Arrays.stream(s.split("(?<=[.!?:])\\s")).filter(x -> !CONDITIONAL.matcher(x).find()).toList());
    }

    private static final String MONTH = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?";
    private static final String CLOCK = "(?:[^.]{0,12}?\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm))?";
    private static final String BEFORE = "\\b(?:by|before|until|till|due|deadline|scheduled (?:for|on))\\b[^.!?]{0,30}?";
    private static final Pattern MONTH_DAY = p(BEFORE + "\\b" + MONTH + " (\\d{1,2})(?:st|nd|rd|th)?\\b(?:,? (\\d{4}))?" + CLOCK);
    private static final Pattern DAY_MONTH = p(BEFORE + "\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? " + MONTH + "(?:,? (\\d{4}))?" + CLOCK);
    private static final Pattern DAY_FIRST = p(BEFORE + "\\b(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})" + CLOCK);
    private static final Pattern WITHIN = p("\\b(?:within|expires? (?:in|after)|valid for|in)(?: the)?(?: next)? (\\d{1,3}) ?-?(hours?|hrs?|days?)\\b");
    private static final Pattern ASKS_YOU = p("complete|expire|submit|link|assessment|test|valid|deadline|respond|finish|attempt");
    private static final Pattern THEY_WILL = p("\\b(we|our team|team|they)('ll| will)\\b|get back");
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec");

    /** The earliest deadline the email gives, or null. Dates written with slashes are read day first. */
    static LocalDateTime deadline(String text, LocalDateTime sent) {
        var found = new ArrayList<LocalDateTime>();
        text = text.replaceAll("\\s+", " ");
        var m = MONTH_DAY.matcher(text);
        while (m.find()) add(found, sent, m.group(3), MONTHS.indexOf(m.group(1).toLowerCase()) + 1, m.group(2), m.group(4), m.group(5), m.group(6));
        m = DAY_MONTH.matcher(text);
        while (m.find()) add(found, sent, m.group(3), MONTHS.indexOf(m.group(2).toLowerCase()) + 1, m.group(1), m.group(4), m.group(5), m.group(6));
        m = DAY_FIRST.matcher(text);
        while (m.find()) add(found, sent, m.group(3), Integer.parseInt(m.group(2)), m.group(1), m.group(4), m.group(5), m.group(6));
        for (String sentence : text.split("(?<=[.!?])\\s")) {
            if (!ASKS_YOU.matcher(sentence).find() || THEY_WILL.matcher(sentence).find()) continue;
            m = WITHIN.matcher(sentence);
            while (m.find()) {
                int n = Integer.parseInt(m.group(1));
                found.add(m.group(2).toLowerCase().startsWith("h") ? sent.plusHours(n) : sent.plusDays(n));
            }
        }
        return found.stream().filter(d -> d.isAfter(sent) && d.isBefore(sent.plusDays(90))).min(LocalDateTime::compareTo).orElse(null);
    }

    private static void add(List<LocalDateTime> out, LocalDateTime sent, String year, int month, String day, String hour, String minute, String half) {
        try {
            LocalDate d = LocalDate.of(year == null ? sent.getYear() : Integer.parseInt(year), month, Integer.parseInt(day));
            if (year == null && d.isBefore(sent.toLocalDate())) d = d.plusYears(1);
            LocalTime t = LocalTime.of(23, 59);
            if (hour != null) t = LocalTime.of(Integer.parseInt(hour) % 12 + (half.equalsIgnoreCase("pm") ? 12 : 0), minute == null ? 0 : Integer.parseInt(minute));
            out.add(d.atTime(t));
        } catch (DateTimeException ignored) { } // Not a real date, such as 31 Feb.
    }
}
