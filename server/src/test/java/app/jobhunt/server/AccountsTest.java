package app.jobhunt.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class AccountsTest {
    private static final String PW = "correct horse", IP = "1.1.1.1";
    @TempDir Path dir;
    private final List<String> sent = new ArrayList<>();
    private Keys keys;
    private Accounts accounts;

    @BeforeEach void open() throws Exception {
        keys = new Keys(dir);
        accounts = new Accounts(dir.resolve("a.db"), keys, new Mailer(Config.load(Map.of())) { @Override void send(String to, String subject, String text) { sent.add(subject); } });
    }
    @AfterEach void shut() throws Exception { accounts.close(); }

    private static String get(Map<String, Object> m, String k) { return (String) m.get(k); }
    private String code() { return sent.getLast().substring(0, 6); }
    private static String error(Executable e) { return assertThrows(ApiError.class, e).code; }
    private Map<String, Object> member() throws Exception { String t = get(accounts.register("Asha", "Asha@B.co", PW, IP), "ticket"); return accounts.verify(t, code()); }

    @Test void accountExistsOnlyAfterTheCode() throws Exception {
        String t = get(accounts.register("Asha", "asha@b.co", PW, IP), "ticket");
        assertEquals("login", error(() -> accounts.login("asha@b.co", PW, IP)));
        assertEquals("asha@b.co", ((Map<?, ?>) accounts.verify(t, code()).get("user")).get("email"));
        assertNotNull(accounts.login("ASHA@b.co", PW, IP).get("access"));
        assertEquals("start_again", error(() -> accounts.verify(t, "000000")));
    }
    @Test void codeLocksAfterFiveWrongTries() throws Exception {
        String t = get(accounts.register("Asha", "asha@b.co", PW, IP), "ticket"), right = code(), wrong = right.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) assertEquals("code", error(() -> accounts.verify(t, wrong)));
        assertEquals("code", error(() -> accounts.verify(t, right)));
    }
    @Test void codeBelongsToItsOwnSignUp() throws Exception {
        String mine = get(accounts.register("Asha", "asha@b.co", PW, IP), "ticket");
        String myCode = code();
        String theirs = get(accounts.register("Eve", "asha@b.co", "attackerpass", IP), "ticket");
        assertEquals("code", error(() -> accounts.verify(theirs, myCode)));
        accounts.verify(mine, myCode);
        assertEquals("login", error(() -> accounts.login("asha@b.co", "attackerpass", IP)));
    }
    @Test void doesNotRevealWhoHasAnAccount() throws Exception {
        member();
        assertEquals(accounts.register("Eve", "asha@b.co", "attackerpass", IP).keySet(), accounts.register("Eve", "new@b.co", "attackerpass", IP).keySet());
        assertEquals(accounts.forgot("asha@b.co", IP).keySet(), accounts.forgot("nobody@b.co", IP).keySet());
    }
    @Test void refreshTokenWorksOnceAndReuseEndsTheSession() throws Exception {
        String first = get(member(), "refresh"), second = get(accounts.refresh(first), "refresh");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("a.db")); var s = db.createStatement()) { s.execute("UPDATE sessions SET used=used-100 WHERE used IS NOT NULL"); }
        assertEquals("signed_out", error(() -> accounts.refresh(first)));
        assertEquals("signed_out", error(() -> accounts.refresh(second)));
    }
    @Test void resetSignsOutEveryDevice() throws Exception {
        String old = get(member(), "refresh"), t = get(accounts.forgot("asha@b.co", IP), "ticket");
        accounts.reset(t, code(), "a brand new one");
        assertEquals("signed_out", error(() -> accounts.refresh(old)));
        assertEquals("login", error(() -> accounts.login("asha@b.co", PW, IP)));
        assertNotNull(accounts.login("asha@b.co", "a brand new one", IP));
    }
    @Test void slowsDownGuessing() throws Exception {
        member();
        for (int i = 0; i < 8; i++) assertEquals("login", error(() -> accounts.login("asha@b.co", "wrong", IP)));
        assertEquals("slow_down", error(() -> accounts.login("asha@b.co", PW, IP)));
        assertNotNull(accounts.login("asha@b.co", PW, "2.2.2.2"), "the owner can still get in from elsewhere");
    }
    @Test void refusesChangedTokens() throws Exception {
        String token = get(member(), "access");
        assertEquals(36, keys.userOf(token).length());
        String[] p = token.split("\\.");
        assertEquals("signed_out", error(() -> keys.userOf(p[0] + "." + p[1].substring(1) + "." + p[2])));
        assertEquals("signed_out", error(() -> keys.userOf("eyJhbGciOiJub25lIn0." + p[1] + ".")));
        assertEquals("signed_out", error(() -> new Keys(Files.createDirectory(dir.resolve("other"))).userOf(token)));
    }
    @Test void deletingRemovesEverything() throws Exception {
        String id = keys.userOf(get(member(), "access"));
        accounts.feedback(id, "It broke", "", null);
        assertEquals("password", error(() -> accounts.delete(id, "wrong", IP)));
        accounts.delete(id, PW, IP);
        assertEquals("signed_out", error(() -> accounts.me(id)));
    }
    @Test void refusesToGoPublicWithoutEmail() {
        assertThrows(IllegalStateException.class, () -> Config.load(Map.of("HOST", "0.0.0.0")));
        var ready = new HashMap<>(Map.of("HOST", "0.0.0.0", "SMTP_HOST", "smtp.x.com", "MAIL_FROM", "a@x.com"));
        assertThrows(IllegalStateException.class, () -> Config.load(ready));
        ready.put("SUPPORT_EMAIL", "help@x.com");
        assertFalse(Config.load(ready).devMode());
    }
}
