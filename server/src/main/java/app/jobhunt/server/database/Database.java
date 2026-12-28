package app.jobhunt.server.database;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One SQLite file. Callers take care of locking. */
public final class Database implements AutoCloseable {
    private final Connection db;
    private final String name;

    public Database(Path file, String... tables) throws SQLException {
        name = file.getFileName().toString().replaceAll("\\.db$", "");
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        run("PRAGMA journal_mode=WAL");
        for (String t : tables) run(t);
    }

    private PreparedStatement prep(String sql, Object... args) throws SQLException {
        var p = db.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    public void run(String sql, Object... args) throws SQLException { try (var p = prep(sql, args)) { p.execute(); } }

    public List<Map<String, Object>> all(String sql, Object... args) throws SQLException {
        try (var p = prep(sql, args); var r = p.executeQuery()) {
            var out = new ArrayList<Map<String, Object>>();
            while (r.next()) {
                var m = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) m.put(r.getMetaData().getColumnLabel(i), r.getObject(i));
                out.add(m);
            }
            return out;
        }
    }

    public Map<String, Object> one(String sql, Object... args) throws SQLException {
        var rows = all(sql, args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** A complete copy, safe to take while the server is running. Keeps the newest 14. */
    public void backup(Path dir) throws SQLException, IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(name + "-" + java.time.LocalDate.now() + ".db");
        if (Files.exists(file)) return;
        run("VACUUM INTO ?", file.toString());
        try (var list = Files.list(dir)) {
            for (Path old : list.filter(p -> p.getFileName().toString().startsWith(name + "-")).sorted(Comparator.reverseOrder()).skip(14).toList()) Files.delete(old);
        }
    }

    @Override public void close() throws SQLException { db.close(); }
}
