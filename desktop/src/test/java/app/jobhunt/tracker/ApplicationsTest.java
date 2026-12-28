package app.jobhunt.tracker;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.TestRules;
import app.jobhunt.jobs.Job;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplicationsTest {
    @TempDir Path dir;
    private Stores store;

    @BeforeEach void open() throws Exception { store = new Stores(dir.resolve("t.db")); store.jobs.changeRules(TestRules.RULES); }
    @AfterEach void shut() throws Exception { store.close(); }

    private static Job job(String id, String title, String place, String text) { return new Job("greenhouse", "acme", id, "Acme", title, place, "https://x", text, "2026-12-01"); }
    private long only(String view) throws Exception { var l = store.jobs.list(view, ""); assertEquals(1, l.size()); return ((Number) l.getFirst().get("id")).longValue(); }

    @Test void neverAppliesTwiceUnnoticed() throws Exception {
        store.jobs.saveBoard("greenhouse", "acme", List.of(job("1", "Java Engineer", "Pune", "")), TestRules.RULES);
        store.applications.mark(only("matches"), "applied", null, null, false);
        assertThrows(Applications.Duplicate.class, () -> store.applications.add(Map.of("company", "ACME", "title", "java engineer"), false));
        store.jobs.saveBoard("greenhouse", "acme", List.of(job("1", "Java Engineer", "Pune", ""), job("2", "Java Engineer", "Pune", "")), TestRules.RULES);
        assertEquals(0, store.jobs.list("matches", "").size());
        assertEquals("applied", store.applications.job(only("tracker")).get("status"));
    }

    @Test void exportComesBackTheSame() throws Exception {
        store.applications.add(Map.of("company", "A, \"B\" Ltd", "title", "=Engineer", "applied_on", "2026-12-20", "channel", "naukri", "notes", "line1\nline2"), false);
        String csv = store.applications.exportCsv();
        assertTrue(csv.contains("'=Engineer"), "must not run as a formula in Excel");
        try (var other = new Stores(dir.resolve("other.db"))) {
            other.applications.importCsv(csv);
            var j = other.jobs.list("tracker", "").getFirst();
            assertEquals("A, \"B\" Ltd", j.get("company")); assertEquals("=Engineer", j.get("title")); assertEquals("line1\nline2", j.get("notes")); assertEquals("naukri", j.get("channel")); assertEquals("2026-12-20", j.get("applied_on"));
        }
    }
}
