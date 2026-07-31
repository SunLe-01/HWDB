package com.huaweidb.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "organization_memberships", schema = "metadata")
class OrganizationMembershipEntity {

    @Id
    @Column(name = "membership_id", nullable = false, length = 64)
    private String membershipId;

    @Column(name = "user_id", nullable = false, unique = true, length = 64)
    private String userId;

    @Column(name = "organization_id", nullable = false, length = 64)
    private String organizationId;

    @Column(name = "job_title", nullable = false, length = 128)
    private String jobTitle;

    protected OrganizationMembershipEntity() {
        // Required by JPA.
    }

    String organizationId() {
        return organizationId;
    }
}
