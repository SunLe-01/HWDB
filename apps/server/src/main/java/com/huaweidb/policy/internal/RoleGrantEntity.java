package com.huaweidb.policy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "role_grants", schema = "metadata")
class RoleGrantEntity {

    @Id
    @Column(name = "grant_id", nullable = false, length = 64)
    private String grantId;

    @Column(name = "policy_set_id", nullable = false, length = 64)
    private String policySetId;

    @Column(name = "role_code", nullable = false, length = 64)
    private String roleCode;

    @Column(name = "action_code", nullable = false, length = 16)
    private String actionCode;

    @Column(name = "resource_pattern", nullable = false, length = 128)
    private String resourcePattern;

    @Column(nullable = false, length = 8)
    private String effect;

    protected RoleGrantEntity() {
        // Required by JPA.
    }

    String actionCode() {
        return actionCode;
    }

    String resourcePattern() {
        return resourcePattern;
    }

    String effect() {
        return effect;
    }
}
