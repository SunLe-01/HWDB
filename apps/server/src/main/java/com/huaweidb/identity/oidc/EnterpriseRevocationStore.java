package com.huaweidb.identity.oidc;

import java.time.Instant;

public interface EnterpriseRevocationStore {

    boolean isTokenRevoked(String tokenId);

    long minimumTokenVersion(String subjectId);

    void revokeToken(String tokenId, Instant expiresAt);

    void requireMinimumTokenVersion(String subjectId, long minimumVersion);
}
