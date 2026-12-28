package app.jobhunt.server.account;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Passwords {
    private static final int ROUNDS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    /** Checked when the email is unknown, so both cases take equally long. */
    static final String DUMMY = hash("not a real password");

    static String hash(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return ROUNDS + "$" + Base64.getEncoder().encodeToString(salt) + "$" + Base64.getEncoder().encodeToString(derive(password, salt, ROUNDS));
    }

    static boolean matches(String password, String stored) {
        String[] p = stored.split("\\$");
        return MessageDigest.isEqual(Base64.getDecoder().decode(p[2]), derive(password, Base64.getDecoder().decode(p[1]), Integer.parseInt(p[0])));
    }

    private static byte[] derive(String password, byte[] salt, int rounds) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, rounds, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
        finally { spec.clearPassword(); }
    }
}
