package app.jobhunt.ai;

import static org.junit.jupiter.api.Assertions.*;

import app.jobhunt.app.Stores;
import app.jobhunt.profile.Profile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AiTest {
    @TempDir Path dir;

    @Test void sendsNothingUntilTurnedOnAndNeverContactDetails() throws Exception {
        var sent = new HashMap<String, JsonNode>();
        try (var store = new Stores(dir.resolve("a.db"))) {
            store.profiles.save(new Profile("Asha Rao", "asha@example.com", "+91 98765 43210", "Noida", "https://linkedin.com/in/asha", "https://github.com/asha", "", List.of("Java"), List.of(new Profile.Work("Acme", "Engineer", "2022-01", "", true, "Built a queue.")), List.of(new Profile.Project("Wallet", "Kafka", "https://github.com/asha/wallet", "Kept a ledger.")), List.of(new Profile.Study("IIT", "B.Tech", "2021")), "asha.pdf"));
            var ai = new Ai(store.db, store.profiles, (path, body) -> { sent.put(path, body); return new ObjectMapper().createObjectNode(); });
            assertThrows(IllegalArgumentException.class, () -> ai.draft("Why us?", null));
            assertTrue(sent.isEmpty());
            ai.turn(true);
            ai.draft("Why us?", Map.of("title", "Engineer", "company", "Litware", "description", "x".repeat(9000)));
            String all = sent.get("/v1/ai/answer").toString();
            for (String secret : List.of("Asha", "asha", "98765", "Noida", "http")) assertFalse(all.contains(secret), secret);
            for (String fact : List.of("Built a queue.", "Kept a ledger.", "Engineer at Litware", "B.Tech")) assertTrue(all.contains(fact), fact);
            assertTrue(all.length() < 7000);
        }
    }
}
