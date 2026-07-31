package com.huaweidb.policy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "policy_sets", schema = "metadata")
class PolicySetEntity {

    @Id
    @Column(name = "policy_set_id", nullable = false, length = 64)
    private String policySetId;

    @Column(name = "policy_code", nullable = false, unique = true, length = 64)
    private String policyCode;

    @Column(name = "policy_version", nullable = false, length = 64)
    private String policyVersion;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PolicySetEntity() {
        // Required by JPA.
    }

    String policySetId() {
        return policySetId;
    }

    String policyVersion() {
        return policyVersion;
    }
}
