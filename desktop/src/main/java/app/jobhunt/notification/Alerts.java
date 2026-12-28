package app.jobhunt.notification;

import java.awt.TrayIcon;
import java.io.IOException;

/** Alerts from the computer itself, seen even when the jobHunt window is closed. */
public final class Alerts {
    private static final boolean MAC = System.getProperty("os.name").toLowerCase().contains("mac");
    private static volatile TrayIcon tray;

    /** On Windows, alerts come from the icon next to the clock. */
    public static void use(TrayIcon icon) { tray = icon; }

    public static void show(String title, String text) {
        try {
            // The text is passed as an argument, never as part of the script, since it can come from an email.
            if (MAC) new ProcessBuilder("osascript", "-e", "on run argv", "-e", "display notification (item 2 of argv) with title (item 1 of argv) sound name \"default\"", "-e", "end run", title, text).start();
            else if (tray != null) tray.displayMessage(title, text, TrayIcon.MessageType.NONE);
            else System.out.println("Reminder: " + title + ": " + text);
        } catch (IOException e) { e.printStackTrace(); }
    }
}
