package app.jobhunt.common;

import app.jobhunt.database.Database;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.SQLException;

/** The choices the person made, or the ones the app starts with. */
public final class SettingsStore {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Database db;

    public SettingsStore(Database db) { this.db = db; }

    public Settings load() throws SQLException, IOException {
        synchronized (db) {
            String saved = db.get("settings");
            if (saved != null) return JSON.readValue(saved, Settings.class);
            try (var in = SettingsStore.class.getResourceAsStream("/defaults.json")) { return JSON.readValue(in, Settings.class); }
        }
    }

    /** Call JobStore.changeRules instead when jobs may need judging again. */
    public void save(Settings s) throws SQLException, IOException { s.check(); db.put("settings", JSON.writeValueAsString(s)); }

    public boolean needsSetup() throws SQLException {
        synchronized (db) {
            return db.get("settings") == null;
        }
    }
}
