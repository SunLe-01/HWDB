package com.huaweidb.identity.oidc.internal;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.identity.oidc.EnterpriseRevocationStore;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Shared fail-closed revocation state for horizontally scaled OIDC resource servers. */
@Component
final class RedisEnterpriseRevocationStore implements EnterpriseRevocationStore {

    private static final String TOKEN_PREFIX = "huaweidb:iam:revoked-token:";
    private static final String SUBJECT_PREFIX = "huaweidb:iam:subject-version:";

    private final HuaweiDbProperties.RedisSettings redisSettings;
    private final Duration subjectStateTtl;
    private RedisClient client;
    private StatefulRedisConnection<String, String> connection;

    @Autowired
    RedisEnterpriseRevocationStore(HuaweiDbProperties properties) {
        this(
                properties.redis(),
                properties.identity().oidc().maximumTokenLifetime().multipliedBy(2));
    }

    RedisEnterpriseRevocationStore(
            HuaweiDbProperties.RedisSettings redisSettings, Duration subjectStateTtl) {
        this.redisSettings = redisSettings;
        this.subjectStateTtl = subjectStateTtl;
    }

    @Override
    public boolean isTokenRevoked(String tokenId) {
        try {
            return commands().exists(key(TOKEN_PREFIX, tokenId)) > 0;
        } catch (RuntimeException exception) {
            throw new AuthenticationRejectedException(exception);
        }
    }

    @Override
    public long minimumTokenVersion(String subjectId) {
        try {
            String value = commands().get(key(SUBJECT_PREFIX, subjectId));
            return value == null ? 1 : Long.parseLong(value);
        } catch (RuntimeException exception) {
            throw new AuthenticationRejectedException(exception);
        }
    }

    @Override
    public void revokeToken(String tokenId, Instant expiresAt) {
        long ttlSeconds = Math.max(1, Duration.between(Instant.now(), expiresAt).toSeconds());
        commands().setex(key(TOKEN_PREFIX, tokenId), ttlSeconds, "1");
    }

    @Override
    public void requireMinimumTokenVersion(String subjectId, long minimumVersion) {
        RedisCommands<String, String> redis = commands();
        String key = key(SUBJECT_PREFIX, subjectId);
        String current = redis.get(key);
        long effective =
                current == null
                        ? minimumVersion
                        : Math.max(minimumVersion, Long.parseLong(current));
        redis.setex(key, subjectStateTtl.toSeconds(), Long.toString(effective));
    }

    private synchronized RedisCommands<String, String> commands() {
        if (connection == null || !connection.isOpen()) {
            RedisURI uri = RedisURI.create(redisSettings.url());
            uri.setPassword(redisSettings.password().reveal().toCharArray());
            client = RedisClient.create(uri);
            connection = client.connect();
            connection.setTimeout(redisSettings.timeout());
        }
        return connection.sync();
    }

    @PreDestroy
    void close() {
        if (connection != null) {
            connection.close();
        }
        if (client != null) {
            client.shutdown();
        }
    }

    private static String key(String prefix, String value) {
        try {
            return prefix
                    + java.util.HexFormat.of()
                            .formatHex(
                                    MessageDigest.getInstance("SHA-256")
                                            .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
