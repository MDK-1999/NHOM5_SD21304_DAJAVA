package vn.fpoly.coffee.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PasswordUtil {
    private static final SecureRandom RANDOM = new SecureRandom();
    private PasswordUtil() {}

    public static String randomToken(int bytes) {
        byte[] random = new byte[bytes];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    public static String fingerprint(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String hash(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(derive(password,salt));
    }

    public static boolean matches(String password,String encoded) {
        String[] fields = encoded.split(":",2);
        if (fields.length != 2) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(fields[0]);
            byte[] hash = Base64.getDecoder().decode(fields[1]);
            return salt.length == 16 && hash.length == 32 && MessageDigest.isEqual(derive(password,salt),hash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static byte[] derive(String password,byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(),salt,600000,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        } finally { spec.clearPassword(); }
    }
}
