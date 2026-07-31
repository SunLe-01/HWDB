package com.huaweidb.contracts.v1;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class ServiceRequestSignature {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private ServiceRequestSignature() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static String sign(
            byte[] secret, String serviceIdentity, Instant timestamp, byte[] requestBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.clone(), HMAC_ALGORITHM));
            mac.update(serviceIdentity.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '\n');
            mac.update(timestamp.toString().getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '\n');
            mac.update(requestBody);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", exception);
        }
    }

    public static boolean verify(
            byte[] secret,
            String serviceIdentity,
            Instant timestamp,
            byte[] requestBody,
            String signature) {
        if (signature == null || !signature.matches("^[0-9a-f]{64}$")) {
            return false;
        }
        byte[] expected =
                HexFormat.of().parseHex(sign(secret, serviceIdentity, timestamp, requestBody));
        byte[] actual = HexFormat.of().parseHex(signature);
        return MessageDigest.isEqual(expected, actual);
    }
}
