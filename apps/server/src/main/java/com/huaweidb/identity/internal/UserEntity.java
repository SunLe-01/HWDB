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

    @Column(name = "password_hash", length = 128)
    private String passwordHash;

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

    String username() {
        return username;
    }

    String passwordHash() {
        return passwordHash;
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

    void initializePasswordHash(String encodedPassword) {
        if (passwordHash != null) {
            return;
        }
        passwordHash = encodedPassword;
        updatedAt = Instant.now();
    }

    void incrementTokenVersion() {
        tokenVersion++;
        updatedAt = Instant.now();
    }
}
