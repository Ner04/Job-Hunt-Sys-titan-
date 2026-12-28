package app.jobhunt.server.account;

import app.jobhunt.server.common.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Signs access tokens (JWT, ES256). The desktop app checks them with the public half, so it never holds a secret. */
public final class Keys {
    static final String ISSUER = "jobhunt";
    static final long ACCESS_SECONDS = 15 * 60;
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
    private final KeyPair pair;
    private final byte[] codeSecret;
    private final String kid;

    public Keys(Path dir) throws IOException, GeneralSecurityException {
        Path file = dir.resolve("signing.key");
        if (!Files.exists(file)) {
            var gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair k = gen.generateKeyPair();
            byte[] secret = new byte[32];
            RANDOM.nextBytes(secret);
            var enc = Base64.getEncoder();
            writePrivate(file, String.join("\n", enc.encodeToString(k.getPrivate().getEncoded()), enc.encodeToString(k.getPublic().getEncoded()), enc.encodeToString(secret)));
        }
        var lines = Files.readAllLines(file).stream().map(Base64.getDecoder()::decode).toList();
        var f = KeyFactory.getInstance("EC");
        PrivateKey priv = f.generatePrivate(new PKCS8EncodedKeySpec(lines.get(0)));
        pair = new KeyPair(f.generatePublic(new X509EncodedKeySpec(lines.get(1))), priv);
        codeSecret = lines.get(2);
        kid = B64.encodeToString(MessageDigest.getInstance("SHA-256").digest(lines.get(1))).substring(0, 12);
    }

    private static void writePrivate(Path file, String text) throws IOException {
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix"))
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(file, text, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    String accessToken(String userId, String email, String name, boolean password) {
        try {
            long now = Instant.now().getEpochSecond();
            var claims = new LinkedHashMap<String, Object>();
            claims.put("iss", ISSUER); claims.put("sub", userId); claims.put("email", email); claims.put("name", name); claims.put("password", password);
            claims.put("iat", now); claims.put("exp", now + ACCESS_SECONDS);
            String body = B64.encodeToString(JSON.writeValueAsBytes(Map.of("alg", "ES256", "typ", "JWT", "kid", kid))) + "." + B64.encodeToString(JSON.writeValueAsBytes(claims));
            var s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initSign(pair.getPrivate());
            s.update(body.getBytes(StandardCharsets.US_ASCII));
            return body + "." + B64.encodeToString(s.sign());
        } catch (GeneralSecurityException | IOException e) { throw new IllegalStateException(e); }
    }

    /** The user id in a valid, unexpired token; otherwise an error. */
    public String userOf(String token) {
        var bad = new ApiError(401, "signed_out", "Please sign in again.");
        try {
            String[] p = token.split("\\.");
            if (p.length != 3) throw bad;
            var head = JSON.readTree(Base64.getUrlDecoder().decode(p[0]));
            if (!"ES256".equals(head.path("alg").asText())) throw bad;
            var s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initVerify(pair.getPublic());
            s.update((p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII));
            if (!s.verify(Base64.getUrlDecoder().decode(p[2]))) throw bad;
            var c = JSON.readTree(Base64.getUrlDecoder().decode(p[1]));
            if (!ISSUER.equals(c.path("iss").asText()) || c.path("exp").asLong() <= Instant.now().getEpochSecond()) throw bad;
            return c.path("sub").asText();
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) { throw bad; }
    }

    public Map<String, Object> jwks() {
        var w = ((ECPublicKey) pair.getPublic()).getW();
        return Map.of("keys", List.of(Map.of("kty", "EC", "crv", "P-256", "alg", "ES256", "use", "sig", "kid", kid, "x", coordinate(w.getAffineX()), "y", coordinate(w.getAffineY()))));
    }

    private static String coordinate(BigInteger v) {
        byte[] b = v.toByteArray(), out = new byte[32];
        int n = Math.min(b.length, 32);
        System.arraycopy(b, b.length - n, out, 32 - n, n);
        return B64.encodeToString(Arrays.copyOf(out, 32));
    }

    static String random(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return B64.encodeToString(b);
    }

    static String sixDigits() { return "%06d".formatted(RANDOM.nextInt(1_000_000)); }

    /** Keyed, because a plain hash of six digits can be guessed in an instant. */
    public String mac(String text) {
        try {
            var m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(codeSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
