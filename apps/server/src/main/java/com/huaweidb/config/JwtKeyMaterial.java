package com.huaweidb.config;

import com.huaweidb.config.security.SecretValue;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

public final class JwtKeyMaterial {

    private JwtKeyMaterial() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static SecretKey hmacSha256Key(SecretValue configuredSecret) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] key = digest.digest(configuredSecret.reveal().getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(key, "HmacSHA256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
