package app.jobhunt.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Starts jobHunt when the person signs in to their computer, so reminders keep coming after a restart. */
final class Autostart {
    private static final String OS = System.getProperty("os.name").toLowerCase(), KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    /** Set by the installer build. Missing when run from source, where there is no installed app to start. */
    private static final String APP = System.getProperty("jpackage.app-path");

    static boolean possible() { return APP != null && (OS.contains("mac") || OS.contains("win")); }

    private static Path plist() { return Path.of(System.getProperty("user.home"), "Library", "LaunchAgents", "app.jobhunt.desktop.plist"); }

    static boolean on() {
        if (!possible()) return false;
        try { return OS.contains("mac") ? Files.exists(plist()) : run("reg", "query", KEY, "/v", "JobHunt"); }
        catch (IOException e) { return false; }
    }

    static void set(boolean on) throws IOException {
        if (!possible()) throw new IllegalArgumentException("This works once jobHunt is installed from its installer.");
        if (OS.contains("mac")) {
            if (!on) { Files.deleteIfExists(plist()); return; }
            Files.createDirectories(plist().getParent());
            // Read by macOS at the next sign-in, so nothing needs starting now.
            Files.writeString(plist(), plist(APP));
        } else if (on ? !run("reg", "add", KEY, "/v", "JobHunt", "/t", "REG_SZ", "/d", "\"" + APP + "\" --background", "/f") : on() && !run("reg", "delete", KEY, "/v", "JobHunt", "/f"))
            throw new IOException("Windows did not accept the change.");
    }

    static String plist(String app) {
        String safe = app.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0"><dict>
                  <key>Label</key><string>app.jobhunt.desktop</string>
                  <key>ProgramArguments</key><array><string>%s</string><string>--background</string></array>
                  <key>RunAtLoad</key><true/>
                </dict></plist>
                """.formatted(safe);
    }

    private static boolean run(String... command) throws IOException {
        var p = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try { return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }
}
