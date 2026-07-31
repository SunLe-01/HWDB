package com.huaweidb.identity.internal;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_roles", schema = "metadata")
class UserRoleEntity {

    @EmbeddedId private UserRoleId id;

    protected UserRoleEntity() {
        // Required by JPA.
    }

    String roleCode() {
        return id.roleCode();
    }
}
