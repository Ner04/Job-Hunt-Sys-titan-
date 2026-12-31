package app.jobhunt.server.account;

import app.jobhunt.server.common.ApiError;
import app.jobhunt.server.common.Limiter;
import app.jobhunt.server.database.Database;
import app.jobhunt.server.notification.Mailer;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Accounts, email codes and sessions.
 * An account exists only once its email is proven: until then the details wait beside the code, tied to a ticket
 * that only the browser that signed up holds. So nobody can claim an address, or slip in their own password.
 */
public final class Accounts implements AutoCloseable {
    private static final int CODE_SECONDS = 600, RESEND_SECONDS = 60, CODE_TRIES = 5;
    private static final long REFRESH_SECONDS = 30L * 24 * 3600, REUSE_GRACE = 30;
    private final Database db;
    private final Keys keys;
    private final Mailer mail;
    private final Limiter limit = new Limiter();

    public Accounts(Path file, Keys keys, Mailer mail) throws SQLException {
        this.keys = keys;
        this.mail = mail;
        db = new Database(file,
            "CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY, email TEXT NOT NULL UNIQUE, name TEXT NOT NULL, password TEXT NOT NULL, created INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS codes(ticket TEXT PRIMARY KEY, purpose TEXT NOT NULL, email TEXT NOT NULL, name TEXT, password TEXT, code TEXT NOT NULL, expires INTEGER NOT NULL, sent INTEGER NOT NULL, tries INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, family TEXT NOT NULL, user_id TEXT NOT NULL, expires INTEGER NOT NULL, used INTEGER)",
            "CREATE TABLE IF NOT EXISTS feedback(id INTEGER PRIMARY KEY, user_id TEXT NOT NULL, at INTEGER NOT NULL, message TEXT NOT NULL, details TEXT)",
            "CREATE INDEX IF NOT EXISTS sessions_family ON sessions(family)");
        if (db.all("PRAGMA table_info(users)").stream().noneMatch(c -> "google".equals(c.get("name")))) db.run("ALTER TABLE users ADD COLUMN google TEXT");
        db.run("CREATE UNIQUE INDEX IF NOT EXISTS users_google ON users(google)");
    }

    private void run(String sql, Object... args) throws SQLException { db.run(sql, args); }
    private Map<String, Object> one(String sql, Object... args) throws SQLException { return db.one(sql, args); }

    private static long now() { return Instant.now().getEpochSecond(); }
    private static long num(Object o) { return ((Number) o).longValue(); }

    private static String email(String raw) {
        String e = raw == null ? "" : raw.strip().toLowerCase();
        if (e.length() > 254 || !e.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,}")) throw new ApiError(400, "email", "Enter a valid email address.");
        return e;
    }

    private static void checkPassword(String p) {
        if (p == null || p.length() < 10) throw new ApiError(400, "password", "Use at least 10 characters.");
        if (p.length() > 200) throw new ApiError(400, "password", "Use 200 characters or fewer.");
    }

    public Map<String, Object> register(String name, String rawEmail, String password, String ip) throws SQLException {
        String e = email(rawEmail), n = name == null ? "" : name.strip();
        if (n.isEmpty() || n.length() > 80) throw new ApiError(400, "name", "Enter your name.");
        checkPassword(password);
        limitSending(e, ip);
        String hash = Passwords.hash(password);
        synchronized (this) {
            boolean taken = one("SELECT 1 AS x FROM users WHERE email=?", e) != null;
            return issue(taken ? "taken" : "register", e, n, hash);
        }
    }

    public Map<String, Object> forgot(String rawEmail, String ip) throws SQLException {
        String e = email(rawEmail);
        limitSending(e, ip);
        synchronized (this) { return issue(one("SELECT 1 AS x FROM users WHERE email=?", e) != null ? "reset" : "unknown", e, null, null); }
    }

    private void limitSending(String email, String ip) {
        mail.needed();
        limit.hit("send-ip " + ip, 20, 60);
        limit.hit("send " + email, 5, 60);
    }

    private Map<String, Object> issue(String purpose, String email, String name, String password) throws SQLException {
        run("DELETE FROM codes WHERE expires < ?", now() - 3600);
        String ticket = Keys.random(24), code = Keys.sixDigits();
        run("INSERT INTO codes(ticket,purpose,email,name,password,code,expires,sent) VALUES(?,?,?,?,?,?,?,?)", ticket, purpose, email, name, password, keys.mac(ticket + code), now() + CODE_SECONDS, now());
        deliver(purpose, email, code);
        return Map.of("ticket", ticket, "resendIn", RESEND_SECONDS, "onScreen", mail.onScreen());
    }

    private void deliver(String purpose, String email, String code) {
        switch (purpose) {
            case "register" -> mail.send(email, code + " is your jobHunt code", "Your code is " + code + "\n\nEnter it in jobHunt to confirm this email address. It works for 10 minutes.\n\nIf you did not sign up, ignore this email. No account is created without the code.");
            case "reset" -> mail.send(email, code + " is your jobHunt password code", "Your code is " + code + "\n\nEnter it in jobHunt to choose a new password. It works for 10 minutes.\n\nIf you did not ask for this, ignore this email. Your password stays the same.");
            case "taken" -> mail.send(email, "You already have a jobHunt account", "Someone tried to sign up to jobHunt with this email, which already has an account.\n\nIf it was you, sign in instead, or choose \"Forgot password\". If not, you can ignore this email.");
            // Unknown address: the screen gives nothing away. Only the owner, testing without email, is told in the server window.
            default -> { if (mail.onScreen()) System.out.println("\nNo jobHunt account uses " + email + ", so there is no code.\n"); }
        }
    }

    public Map<String, Object> resend(String ticket, String ip) throws SQLException {
        Map<String, Object> c;
        synchronized (this) { c = one("SELECT * FROM codes WHERE ticket=?", ticket); }
        if (c == null) throw new ApiError(400, "start_again", "That took too long. Please start again.");
        if (now() - num(c.get("sent")) < RESEND_SECONDS) throw new ApiError(429, "slow_down", "Wait a minute before asking for another code.");
        limitSending((String) c.get("email"), ip);
        String code = Keys.sixDigits();
        synchronized (this) { run("UPDATE codes SET code=?, expires=?, sent=?, tries=0 WHERE ticket=?", keys.mac(ticket + code), now() + CODE_SECONDS, now(), ticket); }
        deliver((String) c.get("purpose"), (String) c.get("email"), code);
        return Map.of("resendIn", RESEND_SECONDS);
    }

    /** Uses up the code, or explains what is wrong with it. */
    private Map<String, Object> redeem(String ticket, String code, String purpose) throws SQLException {
        var c = one("SELECT * FROM codes WHERE ticket=?", ticket);
        if (c == null) throw new ApiError(400, "start_again", "That took too long. Please start again.");
        if (num(c.get("expires")) < now()) throw new ApiError(400, "code", "That code has expired. Ask for a new one.");
        if (num(c.get("tries")) >= CODE_TRIES) throw new ApiError(400, "code", "Too many wrong codes. Ask for a new one.");
        run("UPDATE codes SET tries=tries+1 WHERE ticket=?", ticket);
        String given = code == null ? "" : code.replaceAll("\\s", "");
        boolean right = MessageDigest.isEqual(keys.mac(ticket + given).getBytes(), ((String) c.get("code")).getBytes());
        if (!right || !purpose.equals(c.get("purpose"))) throw new ApiError(400, "code", "That code is not right. Check the latest email.");
        run("DELETE FROM codes WHERE ticket=?", ticket);
        return c;
    }

    public synchronized Map<String, Object> verify(String ticket, String code) throws SQLException {
        var c = redeem(ticket, code, "register");
        if (one("SELECT 1 AS x FROM users WHERE email=?", c.get("email")) != null) throw new ApiError(400, "start_again", "This email already has an account. Sign in instead.");
        String id = UUID.randomUUID().toString();
        run("INSERT INTO users(id,email,name,password,created) VALUES(?,?,?,?,?)", id, c.get("email"), c.get("name"), c.get("password"), now());
        return session(id, UUID.randomUUID().toString());
    }

    public Map<String, Object> reset(String ticket, String code, String password) throws SQLException {
        checkPassword(password);
        String hash = Passwords.hash(password);
        synchronized (this) {
            var c = redeem(ticket, code, "reset");
            var u = one("SELECT id FROM users WHERE email=?", c.get("email"));
            if (u == null) throw new ApiError(400, "start_again", "Please start again.");
            run("UPDATE users SET password=? WHERE id=?", hash, u.get("id"));
            run("DELETE FROM sessions WHERE user_id=?", u.get("id")); // signs out every device
            mail.send((String) c.get("email"), "Your jobHunt password was changed", "Your jobHunt password was just changed, and every device was signed out.\n\nIf this was not you, someone can read your email. Secure your email account first, then choose \"Forgot password\" in jobHunt.");
            return session((String) u.get("id"), UUID.randomUUID().toString());
        }
    }

    public Map<String, Object> login(String rawEmail, String password, String ip) throws SQLException {
        String e = email(rawEmail), key = "login " + ip + " " + e;
        limit.hit("login-ip " + ip, 60, 15);
        limit.hit(key, 8, 15);
        Map<String, Object> u;
        synchronized (this) { u = one("SELECT * FROM users WHERE email=?", e); }
        String given = password == null || password.length() > 200 ? "" : password;
        boolean usable = u != null && !((String) u.get("password")).isEmpty(); // empty: made with Google
        if (!Passwords.matches(given, usable ? (String) u.get("password") : Passwords.DUMMY) || !usable)
            throw new ApiError(401, "login", "That email and password do not match.");
        limit.clear(key);
        synchronized (this) { return session((String) u.get("id"), UUID.randomUUID().toString()); }
    }

    /** Signs in with Google, making the account on the first visit. Such an account has no password until its owner sets one. */
    public synchronized Map<String, Object> google(GoogleSignIn.Who who) throws SQLException {
        var u = one("SELECT id FROM users WHERE google=?", who.id());
        if (u == null) {
            // Google may have checked an outside address years ago, and someone else may hold it now.
            if (!who.owned()) throw new ApiError(400, "google", "Google does not run that mailbox, so please use your email and a password instead.");
            u = one("SELECT id FROM users WHERE email=?", email(who.email()));
            if (u != null) run("UPDATE users SET google=? WHERE id=?", who.id(), u.get("id"));
            else {
                String name = who.name().strip();
                if (name.isEmpty()) name = who.email().substring(0, who.email().indexOf('@'));
                u = Map.of("id", UUID.randomUUID().toString());
                run("INSERT INTO users(id,email,name,password,created,google) VALUES(?,?,?,'',?,?)", u.get("id"), who.email(), name.length() > 80 ? name.substring(0, 80) : name, now(), who.id());
            }
        }
        return session((String) u.get("id"), UUID.randomUUID().toString());
    }

    public void limitGoogle(String ip) { limit.hit("google " + ip, 30, 15); }

    private Map<String, Object> session(String userId, String family) throws SQLException {
        var u = one("SELECT id, email, name FROM users WHERE id=?", userId);
        if (u == null) throw new ApiError(401, "signed_out", "Please sign in again.");
        run("DELETE FROM sessions WHERE expires < ?", now());
        String refresh = Keys.random(32);
        run("INSERT INTO sessions(token,family,user_id,expires) VALUES(?,?,?,?)", keys.mac(refresh), family, userId, now() + REFRESH_SECONDS);
        return Map.of("access", keys.accessToken(userId, (String) u.get("email"), (String) u.get("name"), num(one("SELECT password<>'' AS p FROM users WHERE id=?", userId).get("p")) == 1), "refresh", refresh, "expiresIn", Keys.ACCESS_SECONDS, "user", u);
    }

    /** Every refresh token works once. If an old one turns up later, someone copied it, so that whole session ends. */
    public synchronized Map<String, Object> refresh(String token) throws SQLException {
        var s = one("SELECT * FROM sessions WHERE token=?", keys.mac(token == null ? "" : token));
        if (s == null || num(s.get("expires")) < now()) throw new ApiError(401, "signed_out", "Please sign in again.");
        // A short grace period covers a reply lost to a dropped connection.
        if (s.get("used") != null && now() - num(s.get("used")) > REUSE_GRACE) {
            run("DELETE FROM sessions WHERE family=?", s.get("family"));
            throw new ApiError(401, "signed_out", "Please sign in again.");
        }
        run("UPDATE sessions SET used=COALESCE(used,?) WHERE token=?", now(), s.get("token"));
        return session((String) s.get("user_id"), (String) s.get("family"));
    }

    public synchronized Map<String, Object> logout(String token) throws SQLException {
        var s = one("SELECT family FROM sessions WHERE token=?", keys.mac(token == null ? "" : token));
        if (s != null) run("DELETE FROM sessions WHERE family=?", s.get("family"));
        return Map.of("ok", true);
    }

    public synchronized Map<String, Object> me(String userId) throws SQLException {
        var u = one("SELECT id, email, name FROM users WHERE id=?", userId);
        if (u == null) throw new ApiError(401, "signed_out", "Please sign in again.");
        return u;
    }

    public Map<String, Object> delete(String userId, String password, String ip) throws SQLException {
        limit.hit("delete " + userId, 5, 15);
        Map<String, Object> u;
        synchronized (this) { u = one("SELECT * FROM users WHERE id=?", userId); }
        if (u != null && ((String) u.get("password")).isEmpty()) {
            if (password == null || !password.strip().equalsIgnoreCase((String) u.get("email"))) throw new ApiError(400, "password", "Type your email address exactly to confirm.");
        } else if (u == null || password == null || password.length() > 200 || !Passwords.matches(password, (String) u.get("password"))) throw new ApiError(400, "password", "That password is not right.");
        synchronized (this) {
            run("DELETE FROM sessions WHERE user_id=?", userId);
            run("DELETE FROM feedback WHERE user_id=?", userId);
            run("DELETE FROM codes WHERE email=?", u.get("email"));
            run("DELETE FROM users WHERE id=?", userId);
        }
        return Map.of("ok", true);
    }

    public Map<String, Object> feedback(String userId, String message, String details, String support) throws SQLException {
        String text = message.strip();
        if (text.isEmpty() || text.length() > 5000) throw new ApiError(400, "message", "Describe the problem in 5,000 characters or fewer.");
        if (details.length() > 60_000) throw new ApiError(400, "message", "The details are too long.");
        limit.hit("feedback " + userId, 5, 60);
        String email;
        synchronized (this) {
            email = (String) me(userId).get("email");
            run("INSERT INTO feedback(user_id,at,message,details) VALUES(?,?,?,?)", userId, now(), text, details);
        }
        if (support != null) mail.send(support, "jobHunt problem report", "From: " + email + "\n\n" + text + "\n\n" + details);
        return Map.of("ok", true);
    }

    public synchronized void check() throws SQLException { one("SELECT COUNT(*) AS n FROM users"); }

    /** The account with this email, or null. */
    public synchronized String idOf(String rawEmail) throws SQLException {
        var u = one("SELECT id FROM users WHERE email=?", email(rawEmail));
        return u == null ? null : (String) u.get("id");
    }

    public synchronized void backup(Path dir) throws SQLException, IOException { db.backup(dir); }

    @Override public synchronized void close() throws SQLException { db.close(); }
}
