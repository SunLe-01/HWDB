package com.huaweidb.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "refresh_tokens", schema = "metadata")
class RefreshTokenEntity {

    @Id
    @Column(name = "refresh_token_id", nullable = false, length = 64)
    private String refreshTokenId;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "rotated_to_token_id", length = 64)
    private String rotatedToTokenId;

    protected RefreshTokenEntity() {
        // Required by JPA.
    }

    RefreshTokenEntity(
            String refreshTokenId,
            String userId,
            String tokenHash,
            long tokenVersion,
            Instant issuedAt,
            Instant expiresAt) {
        this.refreshTokenId = refreshTokenId;
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.tokenVersion = tokenVersion;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    String refreshTokenId() {
        return refreshTokenId;
    }

    String userId() {
        return userId;
    }

    long tokenVersion() {
        return tokenVersion;
    }

    Instant expiresAt() {
        return expiresAt;
    }

    boolean isRevoked() {
        return revokedAt != null;
    }

    boolean wasRotated() {
        return rotatedToTokenId != null;
    }

    void revoke(Instant revokedAt) {
        if (this.revokedAt == null) {
            this.revokedAt = revokedAt;
        }
    }

    void rotateTo(String nextTokenId, Instant rotatedAt) {
        revoke(rotatedAt);
        rotatedToTokenId = nextTokenId;
    }
}
