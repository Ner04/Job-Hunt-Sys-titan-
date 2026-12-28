package app.jobhunt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Everything that belongs to one signed-in person: their tracker, searches, mail and reminders. */
final class Workspace implements AutoCloseable {
    interface Notifier { void show(String title, String text); }

    final Store store;
    final Finder finder;
    final Gmail gmail;
    final Applier applier;
    final Path dir;
    private final Notifier notifier;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r, "clock"); t.setDaemon(true); return t; });
    private LocalDateTime mailTried = LocalDateTime.MIN;

    Workspace(Path data, String userId, Notifier notifier, Supplier<Google.Client> google) throws SQLException, IOException {
        this.notifier = notifier;
        dir = data.resolve("users").resolve(userId);
        Files.createDirectories(dir);
        // The first version had no accounts. Whoever signs in first keeps that tracker.
        for (String end : new String[] {"", "-wal", "-shm"})
            if (Files.exists(data.resolve("jobhunt.db" + end)) && (end.isEmpty() ? !Files.exists(dir.resolve("jobhunt.db")) : true))
                Files.move(data.resolve("jobhunt.db" + end), dir.resolve("jobhunt.db" + end), StandardCopyOption.REPLACE_EXISTING);
        store = new Store(dir.resolve("jobhunt.db"));
        finder = new Finder(store);
        gmail = new Gmail(store, dir, google);
        applier = new Applier(store, dir, notifier);
        // Checks the clock instead of waiting for a set time, so work missed while the computer slept is done once it wakes.
        clock.scheduleWithFixedDelay(this::tick, 20, 60, TimeUnit.SECONDS);
    }

    private void tick() {
        try {
            Settings s = store.settings();
            if (!store.needsSetup()) finder.daily(s);
            if (mailTried.isBefore(LocalDateTime.now().minusMinutes(20))) { mailTried = LocalDateTime.now(); gmail.sync(); }
            if (s.reminders()) for (var r : store.dueReminders()) notifier.show(r.get("heading"), r.get("title"));
            report(s);
            store.backup(dir.resolve("backups"));
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void report(Settings s) throws Exception {
        String last = store.get("last_report"), today = LocalDate.now().toString();
        if (!s.report() || LocalTime.now().isBefore(LocalTime.parse(s.reportTime())) || (last != null && last.startsWith(today))) return;
        var r = store.report(last == null ? LocalDate.now().atStartOfDay().toString() : last);
        store.put("last_report", Store.now());
        notifier.show("Your job hunt today", r.shortText());
        if (s.reportEmail()) gmail.sendToSelf("Job hunt report: " + r.shortText(), r.text());
    }

    @Override public void close() {
        applier.close();
        clock.shutdownNow();
        try { store.close(); } catch (SQLException e) { e.printStackTrace(); }
    }
}
