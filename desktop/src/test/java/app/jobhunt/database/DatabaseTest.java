package app.jobhunt.database;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.TestRules;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatabaseTest {
    @TempDir Path dir;
    private Stores store;

    @BeforeEach void open() throws Exception { store = new Stores(dir.resolve("t.db")); store.jobs.changeRules(TestRules.RULES); }
    @AfterEach void shut() throws Exception { store.close(); }

    @Test void backupIsACompleteCopy() throws Exception {
        store.applications.add(Map.of("company", "Acme", "title", "Engineer"), false);
        store.db.backup(dir.resolve("b")); store.db.backup(dir.resolve("b"));
        try (var copy = new Stores(dir.resolve("b").resolve("jobhunt-" + LocalDate.now() + ".db"))) { assertEquals(1, copy.jobs.list("tracker", "").size()); }
    }
}
