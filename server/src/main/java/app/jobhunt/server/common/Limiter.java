package app.jobhunt.server.common;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Counts recent attempts in memory. A restart clears it, which is fine for one server. */
public final class Limiter {
    private record Window(ArrayDeque<Long> hits, long millis) {}
    private final Map<String, Window> seen = new HashMap<>();

    public synchronized void hit(String key, int max, int minutes) {
        if (!allows(key, max, minutes)) throw new ApiError(429, "slow_down", "Too many tries. Wait a few minutes and try again.");
        seen.get(key).hits.add(System.currentTimeMillis());
    }

    synchronized boolean allows(String key, int max, int minutes) {
        long now = System.currentTimeMillis();
        if (seen.size() > 50_000) seen.values().removeIf(w -> w.hits.isEmpty() || w.hits.peekLast() < now - w.millis);
        var w = seen.computeIfAbsent(key, k -> new Window(new ArrayDeque<>(), minutes * 60_000L));
        while (!w.hits.isEmpty() && w.hits.peek() < now - w.millis) w.hits.poll();
        return w.hits.size() < max;
    }

    public synchronized void clear(String key) { seen.remove(key); }
}
