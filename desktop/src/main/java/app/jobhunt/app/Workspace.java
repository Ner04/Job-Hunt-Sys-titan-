package app.jobhunt.app;

import app.jobhunt.account.Account;
import app.jobhunt.account.Google;
import app.jobhunt.ai.Ai;
import app.jobhunt.applying.Applier;
import app.jobhunt.common.Settings;
import app.jobhunt.database.Database;
import app.jobhunt.jobs.Finder;
import app.jobhunt.mail.Gmail;
import app.jobhunt.notification.Notifier;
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
    final Stores store;
    final Finder finder;
    final Gmail gmail;
    final Applier applier;
    final Ai ai;
    final Path dir;
    private final Notifier notifier;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r, "clock"); t.setDaemon(true); return t; });
    private LocalDateTime mailTried = LocalDateTime.MIN;

    Workspace(Path data, String userId, Account account, Notifier notifier, Supplier<Google.Client> google) throws SQLException, IOException {
        this.notifier = notifier;
        dir = data.resolve("users").resolve(userId);
        Files.createDirectories(dir);
        // The first version had no accounts. Whoever signs in first keeps that tracker.
        for (String end : new String[] {"", "-wal", "-shm"})
            if (Files.exists(data.resolve("jobhunt.db" + end)) && (end.isEmpty() ? !Files.exists(dir.resolve("jobhunt.db")) : true))
                Files.move(data.resolve("jobhunt.db" + end), dir.resolve("jobhunt.db" + end), StandardCopyOption.REPLACE_EXISTING);
        store = new Stores(dir.resolve("jobhunt.db"));
        finder = new Finder(store.db, store.jobs, store.settings);
        gmail = new Gmail(store.db, store.mail, store.settings, dir, google);
        ai = new Ai(store.db, store.profiles, account::askSlowly);
        applier = new Applier(store.applications, store.jobs, store.answers, store.profiles, store.settings, ai, store.resumes, dir, notifier);
        // Checks the clock instead of waiting for a set time, so work missed while the computer slept is done once it wakes.
        clock.scheduleWithFixedDelay(this::tick, 20, 60, TimeUnit.SECONDS);
    }

    private void tick() {
        try {
            Settings s = store.settings.load();
            if (!store.settings.needsSetup()) finder.daily(s);
            if (mailTried.isBefore(LocalDateTime.now().minusMinutes(20))) { mailTried = LocalDateTime.now(); gmail.sync(); }
            if (s.reminders()) for (var r : store.reminders.nowDue()) notifier.show(r.get("heading"), r.get("title"));
            report(s);
            store.db.backup(dir.resolve("backups"));
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void report(Settings s) throws Exception {
        String last = store.db.get("last_report"), today = LocalDate.now().toString();
        if (!s.report() || LocalTime.now().isBefore(LocalTime.parse(s.reportTime())) || (last != null && last.startsWith(today))) return;
        var r = store.reports.report(last == null ? LocalDate.now().atStartOfDay().toString() : last);
        store.db.put("last_report", Database.now());
        notifier.show("Your job hunt today", r.shortText());
        if (s.reportEmail()) gmail.sendToSelf("Job hunt report: " + r.shortText(), r.text());
    }

    @Override public void close() {
        applier.close();
        clock.shutdownNow();
        try { store.close(); } catch (SQLException e) { e.printStackTrace(); }
    }
}
