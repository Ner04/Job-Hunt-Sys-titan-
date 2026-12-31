package app.jobhunt.account;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class GoogleTest {
    private static final Google.Client APP = new Google.Client("id-1", "secret-1");
    private final Google google = new Google(47821);

    private static Map<String, String> sent(Google.Started s) {
        return Arrays.stream(URI.create(s.url()).getRawQuery().split("&")).map(p -> p.split("=", 2)).collect(Collectors.toMap(p -> p[0], p -> URLDecoder.decode(p[1], StandardCharsets.UTF_8)));
    }

    @Test void signingInAsksOnlyWhoYouAre() {
        var q = sent(google.start(APP, true));
        assertEquals("openid email profile", q.get("scope"));
        assertEquals("http://127.0.0.1:47821/oauth/google", q.get("redirect_uri"));
        assertFalse(google.start(APP, true).url().contains("secret-1"), "the secret never goes through the browser");
        assertNull(q.get("access_type"));
    }

    @Test void gmailIsAskedForSeparately() {
        var started = google.start(APP, false);
        var q = sent(started);
        assertTrue(q.get("scope").contains("https://mail.google.com/"));
        assertEquals("offline", q.get("access_type"));
        assertNull(started.attempt());
    }

    @Test void theCodeIsTiedToThisApp() throws Exception {
        var q = sent(google.start(APP, true));
        String verifier = google.back(Map.of("state", q.get("state"))).verifier();
        assertEquals("S256", q.get("code_challenge_method"));
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes())), q.get("code_challenge"));
    }

    @Test void anAnswerWorksOnceAndOnlyForItsOwnSignIn() {
        String first = sent(google.start(APP, true)).get("state"), second = sent(google.start(APP, true)).get("state");
        assertThrows(IllegalArgumentException.class, () -> google.back(Map.of("state", first)), "a newer sign-in replaced it");
        assertThrows(IllegalArgumentException.class, () -> google.back(Map.of("state", second)), "a wrong answer ends the sign-in");
        String third = sent(google.start(APP, true)).get("state");
        assertNotNull(google.back(Map.of("state", third)));
        assertThrows(IllegalArgumentException.class, () -> google.back(Map.of("state", third)));
        assertThrows(IllegalArgumentException.class, () -> google.back(Map.of()));
    }
}
