package com.huaweidb.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "users", schema = "metadata")
class UserEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(nullable = false, unique = true, length = 128)
    private String username;

    @Column(name = "display_name", nullable = false, length = 128)
    private String displayName;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    @Column(name = "authorization_version", nullable = false)
    private long authorizationVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserEntity() {
        // Required by JPA.
    }

    String userId() {
        return userId;
    }

    String status() {
        return status;
    }

    long tokenVersion() {
        return tokenVersion;
    }

    long authorizationVersion() {
        return authorizationVersion;
    }

    void incrementTokenVersion() {
        tokenVersion++;
        updatedAt = Instant.now();
    }
}
