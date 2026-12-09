import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

// Password hashing for the public-auth hardening (Member 2).
// Uses only JDK built-ins from java.security, so the WIX1002 "no external
// libraries" rule still holds. Salt and hash are serialised as lowercase
// hex (just 0-9a-f), which can never corrupt the pipe-delimited users.txt
// format. This class never touches data/ files itself - persistence is
// FileManager's job.
public class PasswordUtil {
    // One SecureRandom for the whole app; re-seeding per call is wasteful.
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    // 16 random bytes -> 32 hex chars. Every user gets a fresh salt, so two
    // users with the same password still store different hashes.
    public static String newSalt() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return toHex(bytes);
    }

    // Session token: 32 hex chars from the same SecureRandom. Unguessable
    // by the same argument as the salt; the token is the only thing a
    // browser/desktop client stores after login.
    public static String newToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return toHex(bytes);
    }

    // SHA-256 over salt + password (salt first, so a rainbow table built
    // for the password alone is useless). Never returns null.
    public static String hash(String password, String salt) {
        String input = (salt == null ? "" : salt) + (password == null ? "" : password);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 ships with every JDK; reaching here means a broken runtime.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    // True only when hashing the offered password with the stored salt
    // reproduces the stored hash. The comparison runs in constant time
    // (same work whether 0 or 32 characters match) so a network attacker
    // cannot leak how close a guess was. A blank expected hash is always
    // "no" - legacy accounts are handled by BaliEcoManager.authenticate,
    // never by this method.
    public static boolean verify(String password, String salt, String expectedHash) {
        if (expectedHash == null || expectedHash.trim().isEmpty()) {
            return false;
        }
        String actual = hash(password, salt);
        String expected = expectedHash.trim().toLowerCase();
        if (actual.length() != expected.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < actual.length(); i++) {
            diff |= actual.charAt(i) ^ expected.charAt(i);
        }
        return diff == 0;
    }

    private static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            out[i * 2] = HEX_DIGITS[value >>> 4];
            out[i * 2 + 1] = HEX_DIGITS[value & 0x0F];
        }
        return new String(out);
    }
}
