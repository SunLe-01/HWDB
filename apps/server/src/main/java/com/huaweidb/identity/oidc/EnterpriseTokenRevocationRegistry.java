package com.huaweidb.identity.oidc;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.huaweidb.identity.AuthenticationRejectedException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Receives IAM revocation state without retaining access tokens or unbounded identity data. */
@Component
public final class EnterpriseTokenRevocationRegistry {

    private final Cache<String, Instant> revokedTokenIds =
            Caffeine.newBuilder()
                    .maximumSize(100_000)
                    .expireAfterWrite(Duration.ofHours(2))
                    .build();
    private final Cache<String, Long> minimumTokenVersions =
            Caffeine.newBuilder()
                    .maximumSize(100_000)
                    .expireAfterAccess(Duration.ofHours(2))
                    .build();
    private final EnterpriseRevocationStore store;

    public EnterpriseTokenRevocationRegistry() {
        this.store = null;
    }

    @Autowired
    public EnterpriseTokenRevocationRegistry(EnterpriseRevocationStore store) {
        this.store = store;
    }

    public void assertActive(
            String subjectId, String tokenId, long tokenVersion, Instant expiresAt) {
        Long minimumVersion;
        if (store == null) {
            minimumVersion = minimumTokenVersions.getIfPresent(subjectId);
        } else {
            minimumVersion = store.minimumTokenVersion(subjectId);
        }
        if (tokenId == null
                || tokenId.isBlank()
                || expiresAt == null
                || !expiresAt.isAfter(Instant.now())
                || isTokenRevoked(tokenId)
                || (minimumVersion != null && tokenVersion < minimumVersion)) {
            throw new AuthenticationRejectedException();
        }
    }

    public void revokeToken(String tokenId, Instant expiresAt) {
        Objects.requireNonNull(tokenId, "tokenId");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (!tokenId.isBlank() && expiresAt.isAfter(Instant.now())) {
            if (store == null) {
                revokedTokenIds.put(tokenId, expiresAt);
            } else {
                store.revokeToken(tokenId, expiresAt);
            }
        }
    }

    public void requireMinimumTokenVersion(String subjectId, long minimumVersion) {
        if (subjectId == null || subjectId.isBlank() || minimumVersion < 1) {
            throw new IllegalArgumentException("A subject and positive token version are required");
        }
        if (store == null) {
            minimumTokenVersions.asMap().merge(subjectId, minimumVersion, Math::max);
        } else {
            store.requireMinimumTokenVersion(subjectId, minimumVersion);
        }
    }

    private boolean isTokenRevoked(String tokenId) {
        return store == null
                ? revokedTokenIds.getIfPresent(tokenId) != null
                : store.isTokenRevoked(tokenId);
    }
}
