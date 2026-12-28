package app.jobhunt.profile;

import app.jobhunt.database.Database;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.SQLException;

/** Keeps the person's details. */
public final class ProfileStore {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Database db;

    public ProfileStore(Database db) { this.db = db; }

    public Profile load() throws SQLException, IOException {
        synchronized (db) {
            String s = db.get("profile");
            return s == null ? null : JSON.readValue(s, Profile.class);
        }
    }

    public void save(Profile p) throws SQLException, IOException { synchronized (db) { db.put("profile", JSON.writeValueAsString(p.checked())); } }
}
