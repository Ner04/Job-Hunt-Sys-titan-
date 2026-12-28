package app.jobhunt.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What a problem report would contain. The person reads it before anything is sent. */
final class Problem {
    private static final int LINES = 80;

    static String details(Path log, String version) throws IOException {
        List<String> all = Files.exists(log) ? new String(Files.readAllBytes(log), java.nio.charset.StandardCharsets.UTF_8).lines().toList() : List.of();
        return "jobHunt " + version + ", " + System.getProperty("os.name") + " " + System.getProperty("os.version") + ", " + System.getProperty("os.arch") + "\n\n"
                + clean(String.join("\n", all.subList(Math.max(0, all.size() - LINES), all.size())), System.getProperty("user.home"));
    }

    /** Takes out email addresses and the home folder, which holds the person's name. */
    static String clean(String s, String home) {
        return s.replace(home, "~").replaceAll("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "(email)");
    }
}
