package app.jobhunt.applying;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.common.Settings;
import app.jobhunt.jobs.Job;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplyingTest {
    @TempDir Path dir;

    @Test void remembersAnswersAndWhatWasSent() throws Exception {
        try (var store = new Stores(dir.resolve("a.db"))) {
            store.answers.save("What is your notice period?", "60 days");
            store.answers.save("Notice period (days)", "30 days");
            assertEquals(1, store.answers.all().size());
            assertEquals("30 days", store.answers.find("Your notice period").get("a"));
            var rules = new ObjectMapper().readValue("{\"maxYears\":9,\"myYears\":4,\"titleAllow\":[\"engineer\"],\"titleBlock\":[],\"locations\":[\"india\"],\"keywords\":{},\"dailySearch\":true,\"dailyTime\":\"09:00\"}", Settings.class);
            store.jobs.addBoard("greenhouse", "acme", 1);
            store.jobs.saveBoard("greenhouse", "acme", List.of(new Job("greenhouse", "acme", "1", "Acme", "Engineer", "India", "https://x.y/1", "Kafka. Pay 22 - 30 LPA", "2026-12-01")), rules);
            long id = ((Number) store.jobs.list("matches", "").getFirst().get("id")).longValue();
            assertEquals("22 to 30 LPA", store.applications.job(id).get("pay"));
            store.applications.keep(id);
            assertEquals(1, store.applications.toApply().size());
            store.applications.draft(id);
            assertEquals("draft", store.applications.job(id).get("status"));
            store.applications.sent(id, Map.of("Notice", "30 days"));
            assertEquals("applied", store.applications.job(id).get("status"));
            assertEquals(1, store.applications.sentToday());
            assertTrue(store.applications.toApply().isEmpty());
            assertNotNull(store.applications.appliedBefore("ACME", "engineer"));
            store.applications.draft(id);
            assertEquals("applied", store.applications.job(id).get("status"), "a sent application never goes back to a draft");
        }
    }
}
