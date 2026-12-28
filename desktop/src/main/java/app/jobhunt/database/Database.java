package app.jobhunt.database;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One SQLite file with one connection. Each feature keeps its own queries and locks on this object while it works,
 * so nothing is seen half-changed.
 */
public final class Database implements AutoCloseable {
    private final Connection db;

    public Database(Path file) throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        Schema.prepare(db);
    }

    /** For repeating one statement many times. Use it only while holding the lock on this object. */
    public PreparedStatement prepare(String sql) throws SQLException { return db.prepareStatement(sql); }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        PreparedStatement p = prepare(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    public synchronized int run(String sql, Object... args) throws SQLException {
        try (var p = prepare(sql, args)) { return p.executeUpdate(); }
    }

    public synchronized List<Map<String, Object>> rows(String sql, Object... args) throws SQLException {
        try (var p = prepare(sql, args); var r = p.executeQuery()) {
            var out = new ArrayList<Map<String, Object>>();
            var meta = r.getMetaData();
            while (r.next()) {
                var row = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= meta.getColumnCount(); i++) row.put(meta.getColumnLabel(i), r.getObject(i));
                out.add(row);
            }
            return out;
        }
    }

    public interface Work<T> { T go() throws SQLException; }

    public synchronized <T> T atomically(Work<T> work) throws SQLException {
        if (!db.getAutoCommit()) return work.go(); // already inside one, which will decide for both
        db.setAutoCommit(false);
        try {
            T out = work.go();
            db.commit();
            return out;
        } catch (SQLException | RuntimeException e) {
            db.rollback();
            throw e;
        } finally {
            db.setAutoCommit(true);
        }
    }

    public synchronized int count(String sql, Object... args) throws SQLException { return ((Number) rows(sql, args).getFirst().get("n")).intValue(); }

    public synchronized String get(String k) throws SQLException {
        var r = rows("SELECT v FROM kv WHERE k=?", k);
        return r.isEmpty() ? null : (String) r.getFirst().get("v");
    }

    public synchronized void put(String k, String v) throws SQLException {
        run("INSERT INTO kv VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, v);
    }

    /** One copy a day, keeping the newest seven. */
    public synchronized void backup(Path dir) throws SQLException, IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("jobhunt-" + LocalDate.now() + ".db");
        if (Files.exists(file)) return;
        run("VACUUM INTO ?", file.toString());
        try (var list = Files.list(dir)) {
            for (Path old : list.filter(p -> p.getFileName().toString().startsWith("jobhunt-")).sorted(java.util.Comparator.reverseOrder()).skip(7).toList()) Files.delete(old);
        }
    }

    public static String now() { return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(); }

    @Override public synchronized void close() throws SQLException { db.close(); }
}
