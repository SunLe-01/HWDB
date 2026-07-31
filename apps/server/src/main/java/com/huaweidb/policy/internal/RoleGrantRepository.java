package com.huaweidb.policy.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface RoleGrantRepository extends JpaRepository<RoleGrantEntity, String> {

    List<RoleGrantEntity> findByPolicySetIdAndRoleCodeIn(
            String policySetId, Collection<String> roleCodes);
}
