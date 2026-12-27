package app.jobhunt;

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
    private final Store store;
    private final Boards boards = new Boards();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicInteger done = new AtomicInteger();
    private LocalDateTime tried;
    private volatile int total;
    private volatile String doing = "", result = "";

    Finder(Store store) { this.store = store; }

    Map<String, Object> progress() {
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

    boolean search() { return start("Reading company job boards", this::searchNow); }

    private String searchNow() throws Exception {
        Settings s = store.settings();
        var fresh = new AtomicInteger();
        var failed = new AtomicInteger();
        var list = store.boards();
        all(list, b -> {
            String source = (String) b.get("source"), board = (String) b.get("board");
            try {
                var jobs = boards.fetch(source, board);
                if (jobs == null) throw new IOException("This board no longer exists");
                fresh.addAndGet(store.saveBoard(source, board, jobs, s));
            } catch (IOException e) {
                failed.incrementAndGet();
                store.boardFailed(source, board, e.getMessage() == null ? "Could not connect" : e.getMessage());
            }
        });
        // A run where nothing answered (no internet) must not count as today's search.
        if (failed.get() < list.size()) store.put("last_search", Store.now());
        return fresh + (fresh.get() == 1 ? " new match" : " new matches") + (failed.get() > 0 ? ". " + failed + " of " + list.size() + " boards could not be read; see Companies." : ".");
    }

    boolean addCompanies(List<String> names) {
        var clean = new LinkedHashSet<String>();
        for (String n : names) {
            // Accept a pasted careers link as well as the bare board name.
            String v = n.strip().replaceAll("^https?://(www\\.)?(job-boards|boards)(\\.eu)?\\.greenhouse\\.io/|^https?://jobs(\\.eu)?\\.lever\\.co/|^https?://jobs\\.ashbyhq\\.com/", "").replaceAll("[/?#].*", "");
            if (!v.isBlank() && v.length() <= 80) clean.add(v);
        }
        if (clean.isEmpty()) throw new IllegalArgumentException("Type at least one company board name.");
        return start("Looking for company job boards", () -> {
            var pairs = new ArrayList<String[]>();
            for (String n : clean) for (String src : Boards.SOURCES) pairs.add(new String[] {src, n});
            var found = new LinkedHashSet<String>();
            var errors = new AtomicInteger();
            all(pairs, p -> {
                try {
                    var jobs = boards.fetch(p[0], p[1]);
                    if (jobs != null && !jobs.isEmpty()) {
                        store.addBoard(p[0], p[1], jobs.size());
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
    void daily(Settings s) throws SQLException {
        String last = store.get("last_search");
        boolean today = last != null && last.startsWith(LocalDate.now().toString());
        boolean triedLately = tried != null && tried.isAfter(LocalDateTime.now().minusMinutes(30));
        if (!s.dailySearch() || today || triedLately || LocalTime.now().isBefore(LocalTime.parse(s.dailyTime())) || store.boards().isEmpty()) return;
        tried = LocalDateTime.now();
        search();
    }
}
