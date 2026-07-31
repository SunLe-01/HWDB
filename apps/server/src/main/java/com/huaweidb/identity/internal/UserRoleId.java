package com.huaweidb.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
class UserRoleId implements Serializable {

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "role_code", nullable = false, length = 64)
    private String roleCode;

    protected UserRoleId() {
        // Required by JPA.
    }

    String userId() {
        return userId;
    }

    String roleCode() {
        return roleCode;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof UserRoleId that)) {
            return false;
        }
        return Objects.equals(userId, that.userId) && Objects.equals(roleCode, that.roleCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, roleCode);
    }
}
