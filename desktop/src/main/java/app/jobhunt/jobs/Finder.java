package app.jobhunt.jobs;

import app.jobhunt.common.Settings;
import app.jobhunt.common.SettingsStore;
import app.jobhunt.database.Database;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the slow work in the background: finding company boards and downloading their jobs. */
public final class Finder {
    private final Database db;
    private final JobStore jobs;
    private final SettingsStore settings;
    private final Boards boards = new Boards();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicInteger done = new AtomicInteger();
    private LocalDateTime tried;
    private volatile int total;
    private volatile String doing = "", result = "";

    public Finder(Database db, JobStore jobs, SettingsStore settings) { this.db = db; this.jobs = jobs; this.settings = settings; }

    public Map<String, Object> progress() {
        var m = new LinkedHashMap<String, Object>();
        m.put("busy", busy.get()); m.put("doing", doing); m.put("done", done.get()); m.put("total", total); m.put("result", result);
        return m;
    }

    private interface Work { String go() throws Exception; }

    private boolean start(String label, Work work) {
        if (!busy.compareAndSet(false, true)) return false;
        doing = label; done.set(0); total = 0; result = "";
        Thread.startVirtualThread(() -> {
            try { result = work.go(); }
            catch (Exception e) { e.printStackTrace(); result = "Something went wrong: " + e.getMessage(); }
            finally { busy.set(false); }
        });
        return true;
    }

    private interface Each<T> { void go(T item) throws Exception; }

    private <T> void all(Collection<T> items, Each<T> each) throws Exception {
        total = items.size(); done.set(0);
        var slots = new Semaphore(8);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var running = new ArrayList<Future<?>>();
            for (T item : items) running.add(pool.submit(() -> {
                slots.acquire();
                try { each.go(item); } finally { slots.release(); done.incrementAndGet(); }
                return null;
            }));
            for (var f : running) f.get();
        }
    }

    public boolean search() { return start("Reading company job boards", this::searchNow); }

    private String searchNow() throws Exception {
        Settings s = settings.load();
        var fresh = new AtomicInteger();
        var failed = new AtomicInteger();
        var list = jobs.boards();
        all(list, b -> {
            String source = (String) b.get("source"), board = (String) b.get("board");
            try {
                var found = boards.fetch(source, board, s);
                if (found == null) throw new IOException("This board no longer exists");
                fresh.addAndGet(jobs.saveBoard(source, board, found.jobs(), s));
            } catch (IOException e) {
                failed.incrementAndGet();
                jobs.boardFailed(source, board, e.getMessage() == null ? "Could not connect" : e.getMessage());
            }
        });
        // A run where nothing answered (no internet) must not count as today's search.
        if (failed.get() < list.size()) db.put("last_search", Database.now());
        return fresh + (fresh.get() == 1 ? " new match" : " new matches") + (failed.get() > 0 ? ". " + failed + " of " + list.size() + " boards could not be read; see Companies." : ".");
    }

    public boolean addCompanies(List<String> names) {
        var clean = new LinkedHashSet<String>();
        for (String n : names) {
            // Accept a pasted careers link as well as the bare board name.
            var big = java.util.regex.Pattern.compile("^https?://([\\w-]+\\.wd\\d+)\\.myworkdayjobs\\.com/(?:[a-z]{2}-[A-Za-z]{2}/)?([\\w-]+)").matcher(n.strip());
            if (big.find()) { clean.add(big.group(1) + "/" + big.group(2)); continue; }
            String v = n.strip().replaceAll("^https?://(www\\.)?(job-boards|boards)(\\.eu)?\\.greenhouse\\.io/|^https?://jobs(\\.eu)?\\.lever\\.co/|^https?://jobs\\.ashbyhq\\.com/|^https?://(jobs|careers)\\.smartrecruiters\\.com/", "").replaceAll("[/?#].*", "");
            if (!v.isBlank() && v.length() <= 80) clean.add(v);
        }
        if (clean.isEmpty()) throw new IllegalArgumentException("Type at least one company board name.");
        return start("Looking for company job boards", () -> {
            var pairs = new ArrayList<String[]>();
            for (String n : clean) if (n.contains("/")) pairs.add(new String[] {"workday", n}); else for (String src : Boards.SOURCES) pairs.add(new String[] {src, n});
            Settings s = settings.load();
            var found = new LinkedHashSet<String>();
            var errors = new AtomicInteger();
            all(pairs, p -> {
                try {
                    var list = boards.fetch(p[0], p[1], s);
                    if (list != null && list.total() > 0) {
                        jobs.addBoard(p[0], p[1], list.total());
                        synchronized (found) { found.add(p[1]); }
                    }
                } catch (IOException e) { errors.incrementAndGet(); }
            });
            if (errors.get() == pairs.size()) return "Could not reach the job boards. Check your internet connection and try again.";
            doing = "Reading company job boards";
            String searched = found.isEmpty() ? "" : " " + searchNow();
            var missing = new ArrayList<>(clean);
            missing.removeAll(found);
            return "Found " + found.size() + " of " + clean.size() + " companies." + searched
                    + (missing.isEmpty() ? "" : " No board found for: " + String.join(", ", missing) + ".")
                    + (errors.get() > 0 ? " Some checks failed (" + errors + "), so try the missing ones again later." : "");
        });
    }

    /** Starts today's search once its time has come, unless it has already run. */
    public void daily(Settings s) throws SQLException {
        String last = db.get("last_search");
        boolean today = last != null && last.startsWith(LocalDate.now().toString());
        boolean triedLately = tried != null && tried.isAfter(LocalDateTime.now().minusMinutes(30));
        if (!s.dailySearch() || today || triedLately || LocalTime.now().isBefore(LocalTime.parse(s.dailyTime())) || jobs.boards().isEmpty()) return;
        tried = LocalDateTime.now();
        search();
    }
}
