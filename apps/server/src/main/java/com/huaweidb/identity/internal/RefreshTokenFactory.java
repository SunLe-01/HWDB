package com.huaweidb.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class RefreshTokenFactory {

    private static final int TOKEN_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();

    IssuedRefreshToken create(
            String userId, long tokenVersion, Instant issuedAt, Duration lifetime) {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        RefreshTokenEntity entity =
                new RefreshTokenEntity(
                        UUID.randomUUID().toString(),
                        userId,
                        hash(value),
                        tokenVersion,
                        issuedAt,
                        issuedAt.plus(lifetime));
        return new IssuedRefreshToken(value, entity);
    }

    String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    record IssuedRefreshToken(String value, RefreshTokenEntity entity) {}
}
