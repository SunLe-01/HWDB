package com.huaweidb.policy.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PolicyConstraintRepository extends JpaRepository<PolicyConstraintEntity, String> {

    List<PolicyConstraintEntity> findByPolicySetIdAndRoleCodeIn(
            String policySetId, Collection<String> roleCodes);
}
