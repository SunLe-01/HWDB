package com.huaweidb.policy.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface AttributeRuleRepository extends JpaRepository<AttributeRuleEntity, String> {

    List<AttributeRuleEntity> findByPolicySetIdAndRoleCodeIn(
            String policySetId, Collection<String> roleCodes);
}
