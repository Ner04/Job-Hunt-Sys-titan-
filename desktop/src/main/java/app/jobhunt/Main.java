package app.jobhunt;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.Taskbar;
import java.awt.TrayIcon;
import java.awt.desktop.AppReopenedListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.BindException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import javax.imageio.ImageIO;

public final class Main {
    /** Fixed, so that the Chrome extension will know where to find the app. */
    static final int PORT = Integer.parseInt(System.getenv().getOrDefault("JOBHUNT_PORT", "47821"));
    static final String URL = "http://127.0.0.1:" + PORT;
    static final String VERSION = System.getProperty("jpackage.app-version", "1.0.0");
    private static final String OS = System.getProperty("os.name").toLowerCase();
    private static final boolean SHOW = System.getenv("JOBHUNT_NO_WINDOW") == null;

    public static void main(String[] args) throws Exception {
        boolean background = args.length > 0 && args[0].equals("--background");
        if (alreadyRunning()) { if (!background) openWindow(); return; }
        Path dir = dataFolder();
        Files.createDirectories(dir);
        if (SHOW) {
            var log = new PrintStream(new FileOutputStream(dir.resolve("app.log").toFile(), Files.exists(dir.resolve("app.log")) && Files.size(dir.resolve("app.log")) < 1_000_000), true);
            System.setOut(log);
            System.setErr(log);
        }
        var account = new Account(dir, System.getenv().getOrDefault("JOBHUNT_SERVER", System.getProperty("jobhunt.server", "http://127.0.0.1:8080")));
        Web web;
        try {
            web = new Web(account, dir, Main::notify, PORT, () -> System.exit(0));
        } catch (BindException e) {
            fail("Another program is using port " + PORT + ", so jobHunt cannot start.");
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(web::close));
        System.out.println("jobHunt is running at " + URL + ", data in " + dir);
        if (SHOW) { addMenu(); if (!background) openWindow(); }
    }

    /** Compares versions such as 1.10.0 and 1.9.2 part by part. */
    static boolean isNewer(String offered, String mine) {
        if (!offered.matches("\\d+(\\.\\d+){0,3}")) return false;
        String[] a = offered.split("\\."), b = mine.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0, y = i < b.length ? Integer.parseInt(b[i].replaceAll("\\D.*", "0")) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static Path dataFolder() {
        String custom = System.getenv("JOBHUNT_DATA"), home = System.getProperty("user.home");
        if (custom != null) return Path.of(custom);
        if (OS.contains("mac")) return Path.of(home, "Library", "Application Support", "JobHunt");
        if (OS.contains("win")) return Path.of(System.getenv().getOrDefault("LOCALAPPDATA", home), "JobHunt");
        return Path.of(home, ".local", "share", "jobhunt");
    }

    private static boolean alreadyRunning() {
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build()) {
            var req = HttpRequest.newBuilder(URI.create(URL + "/api/ping")).timeout(Duration.ofSeconds(2)).build();
            return http.send(req, HttpResponse.BodyHandlers.ofString()).body().contains("\"jobhunt\"");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Opens the dashboard in its own window through Chrome or Edge, or in a normal browser tab when neither is there. */
    static void openWindow() {
        if (!SHOW) return;
        try {
            if (OS.contains("mac")) {
                for (String app : List.of("Google Chrome", "Microsoft Edge"))
                    if (new File("/Applications/" + app + ".app").exists()) {
                        new ProcessBuilder("open", "-na", app, "--args", "--app=" + URL).start();
                        return;
                    }
            } else if (OS.contains("win")) {
                for (String base : new String[] {System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA")})
                    for (String exe : List.of("Google\\Chrome\\Application\\chrome.exe", "Microsoft\\Edge\\Application\\msedge.exe"))
                        if (base != null && new File(base, exe).exists()) {
                            new ProcessBuilder(new File(base, exe).getPath(), "--app=" + URL).start();
                            return;
                        }
            }
            Desktop.getDesktop().browse(URI.create(URL));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** Closing the window leaves the app running for the daily search; this menu brings it back or quits. */
    private static void addMenu() {
        if (GraphicsEnvironment.isHeadless()) return;
        try {
            if (OS.contains("mac") && Desktop.isDesktopSupported()) Desktop.getDesktop().addAppEventListener((AppReopenedListener) e -> openWindow());
            // The Dock would otherwise show the Java cup when run from source.
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) Taskbar.getTaskbar().setIconImage(icon());
            if (!SystemTray.isSupported()) return;
            var menu = new PopupMenu();
            var open = new MenuItem("Open jobHunt");
            open.addActionListener(e -> openWindow());
            var quit = new MenuItem("Quit");
            quit.addActionListener(e -> System.exit(0));
            menu.add(open);
            menu.add(quit);
            var icon = new TrayIcon(icon(), "jobHunt", menu);
            tray = icon;
            icon.setImageAutoSize(true);
            icon.addActionListener(e -> openWindow());
            SystemTray.getSystemTray().add(icon);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static volatile TrayIcon tray;

    static void notify(String title, String text) {
        try {
            // The text is passed as an argument, never as part of the script, since it can come from an email.
            if (OS.contains("mac")) new ProcessBuilder("osascript", "-e", "on run argv", "-e", "display notification (item 2 of argv) with title (item 1 of argv) sound name \"default\"", "-e", "end run", title, text).start();
            else if (tray != null) tray.displayMessage(title, text, TrayIcon.MessageType.NONE);
            else System.out.println("Reminder: " + title + ": " + text);
        } catch (IOException e) { e.printStackTrace(); }
    }

    private static BufferedImage icon() throws IOException {
        try (var in = Main.class.getResourceAsStream("/icon.png")) { return ImageIO.read(in); }
    }

    private static void fail(String message) {
        System.err.println(message);
        if (SHOW && !GraphicsEnvironment.isHeadless()) javax.swing.JOptionPane.showMessageDialog(null, message, "jobHunt", javax.swing.JOptionPane.ERROR_MESSAGE);
        System.exit(1);
    }
}
