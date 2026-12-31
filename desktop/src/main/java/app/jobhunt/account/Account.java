package app.jobhunt.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;

/**
 * Signs the person in through the account server. The tokens stay in this process and its private file;
 * the page only ever gets a random cookie that is worthless outside this computer.
 */
public final class Account {
    public static final class Refused extends RuntimeException {
        public final int status;
        public final String code;
        public Refused(int status, String code, String message) { super(message); this.status = status; this.code = code; }
    }

    public record User(String id, String email, String name, boolean password) {}

    private static final Set<String> OPEN = Set.of("register", "verify", "resend", "login", "forgot", "reset");
    private static final long OFFLINE_SECONDS = 30L * 24 * 3600;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String server;
    private final Path file;
    private ObjectNode session;

    public Account(Path dir, String server) throws IOException {
        var u = URI.create(server);
        if (!"https".equals(u.getScheme()) && !"127.0.0.1".equals(u.getHost())) throw new IllegalArgumentException("The account server must use https: " + server);
        this.server = server.replaceAll("/+$", "");
        file = dir.resolve("session.json");
        if (Files.exists(file) && JSON.readTree(Files.readString(file)) instanceof ObjectNode n) session = n;
    }

    /** Who is signed in. Works offline for 30 days after the last contact with the server. */
    public synchronized User user() {
        if (session == null) return null;
        try {
            JsonNode c = claims(session.path("access").asText(), session.path("jwks"));
            if (Instant.now().getEpochSecond() - session.path("checked").asLong() > OFFLINE_SECONDS) return null;
            return new User(c.path("sub").asText(), c.path("email").asText(), c.path("name").asText(), c.path("password").asBoolean(true));
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) { return null; }
    }

    public synchronized boolean knows(String cookie) {
        return cookie != null && user() != null && MessageDigest.isEqual(sha(cookie).getBytes(), session.path("cookie").asText().getBytes());
    }

    /** Passes a sign-in step to the server. When it signs the person in, returns the new cookie under "cookie". */
    public synchronized ObjectNode step(String name, JsonNode body) throws IOException {
        if (!OPEN.contains(name)) throw new Refused(404, "not_found", "Not found");
        return enter(call("POST", "/v1/" + name, body, null));
    }

    /** Hands Google's one-time code to the server, which asks Google who it belongs to. */
    public synchronized ObjectNode google(String code, String verifier, String redirect) throws IOException {
        return enter(call("POST", "/v1/google", JSON.createObjectNode().put("code", code).put("verifier", verifier).put("redirect", redirect), null));
    }

    private ObjectNode enter(JsonNode r) throws IOException {
        if (!r.has("access")) return (ObjectNode) r;
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        String cookie = HexFormat.of().formatHex(raw);
        keep(r, call("GET", "/v1/jwks", null, null), sha(cookie));
        var out = JSON.createObjectNode();
        out.set("user", r.get("user"));
        out.put("cookie", cookie);
        return out;
    }

    private void keep(JsonNode tokens, JsonNode jwks, String cookieHash) throws IOException {
        try { claims(tokens.path("access").asText(), jwks); }
        catch (GeneralSecurityException | IllegalArgumentException e) { throw new Refused(502, "server", "The account server sent a sign-in that could not be verified."); }
        var s = JSON.createObjectNode();
        s.put("access", tokens.path("access").asText());
        s.put("refresh", tokens.path("refresh").asText());
        s.set("jwks", jwks);
        s.put("cookie", cookieHash);
        s.put("checked", Instant.now().getEpochSecond());
        session = s;
        Path tmp = file.resolveSibling("session.tmp");
        Files.deleteIfExists(tmp);
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(tmp, s.toString());
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Renews the tokens. Returns false only when the server says this session has ended, not when it cannot be reached. */
    public synchronized boolean renew() {
        if (session == null) return false;
        try {
            JsonNode r = call("POST", "/v1/refresh", JSON.createObjectNode().put("refresh", session.path("refresh").asText()), null);
            keep(r, call("GET", "/v1/jwks", null, null), session.path("cookie").asText());
            return true;
        } catch (Refused e) {
            if (e.status != 401) return true;
            forget();
            return false;
        } catch (IOException e) { return true; }
    }

    public synchronized void signOut() {
        if (session == null) return;
        try { call("POST", "/v1/logout", JSON.createObjectNode().put("refresh", session.path("refresh").asText()), null); }
        catch (Refused | IOException e) { System.err.println("Signed out on this computer only: " + e.getMessage()); }
        forget();
    }

    public synchronized void delete(String password) throws IOException {
        if (!renew()) throw new Refused(401, "signed_out", "Please sign in again.");
        call("DELETE", "/v1/me", JSON.createObjectNode().put("password", password), session.path("access").asText());
        forget();
    }

    public String server() { return server; }
    public boolean local() { return "127.0.0.1".equals(URI.create(server).getHost()); }

    /** Public information, or an empty object when the server cannot be reached. */
    public JsonNode info(String path) {
        try { return call("GET", path, null, null); }
        catch (Refused | IOException e) { return JSON.createObjectNode(); }
    }

    public synchronized void send(String path, JsonNode body) throws IOException {
        if (!renew()) throw new Refused(401, "signed_out", "Please sign in again.");
        call("POST", path, body, session.path("access").asText());
    }

    /** Asks the server as the signed-in person, renewing the short-lived token only when it has run out. */
    public synchronized JsonNode ask(String path, JsonNode body) throws IOException {
        if (session == null) throw new Refused(401, "signed_out", "Please sign in again.");
        try { return call("POST", path, body, session.path("access").asText()); }
        catch (Refused e) {
            if (e.status != 401 || !renew()) throw e;
            return call("POST", path, body, session.path("access").asText());
        }
    }

    /** Like ask, for answers that take a while. The rest of the app keeps working in the meantime. */
    public JsonNode askSlowly(String path, JsonNode body) throws IOException {
        String token = token();
        if (token == null) throw new Refused(401, "signed_out", "Please sign in again.");
        try { return call("POST", path, body, token, 60); }
        catch (Refused e) {
            if (e.status != 401 || !renew()) throw e;
            return call("POST", path, body, token(), 60);
        }
    }
    private synchronized String token() { return session == null ? null : session.path("access").asText(); }

    private void forget() {
        session = null;
        try { Files.deleteIfExists(file); } catch (IOException e) { e.printStackTrace(); }
    }

    private JsonNode call(String method, String path, JsonNode body, String bearer) throws IOException { return call(method, path, body, bearer, 20); }

    private JsonNode call(String method, String path, JsonNode body, String bearer, int seconds) throws IOException {
        var req = HttpRequest.newBuilder(URI.create(server + path)).timeout(Duration.ofSeconds(seconds)).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString()));
        if (bearer != null) req.header("Authorization", "Bearer " + bearer);
        HttpResponse<String> r;
        try { r = http.send(req.build(), HttpResponse.BodyHandlers.ofString()); }
        catch (IOException e) { throw new Refused(503, "offline", "Cannot reach the account server. Check that it is running and that you are online."); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        JsonNode n = JSON.readTree(r.body());
        if (r.statusCode() != 200) throw new Refused(r.statusCode(), n.path("code").asText("server"), n.path("error").asText("The account server had a problem. Try again soon."));
        return n;
    }

    /** Checks the signature and issuer. Expiry is not checked: it limits use against the server, not on this computer. */
    private static JsonNode claims(String jwt, JsonNode jwks) throws GeneralSecurityException, IOException {
        String[] p = jwt.split("\\.");
        if (p.length != 3) throw new GeneralSecurityException("Not a token");
        var b64 = Base64.getUrlDecoder();
        JsonNode head = JSON.readTree(b64.decode(p[0]));
        for (JsonNode k : jwks.path("keys")) {
            if (!"ES256".equals(head.path("alg").asText()) || !k.path("kid").asText().equals(head.path("kid").asText())) continue;
            var params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec("secp256r1"));
            var point = new ECPoint(new BigInteger(1, b64.decode(k.path("x").asText())), new BigInteger(1, b64.decode(k.path("y").asText())));
            var s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initVerify(KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, params.getParameterSpec(ECParameterSpec.class))));
            s.update((p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII));
            JsonNode c = JSON.readTree(b64.decode(p[1]));
            if (s.verify(b64.decode(p[2])) && "jobhunt".equals(c.path("iss").asText()) && c.path("sub").asText().matches("[0-9a-f-]{36}")) return c;
        }
        throw new GeneralSecurityException("Token signature is not valid");
    }

    private static String sha(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
