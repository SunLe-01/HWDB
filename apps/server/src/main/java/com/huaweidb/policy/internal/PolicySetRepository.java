package com.huaweidb.policy.internal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PolicySetRepository extends JpaRepository<PolicySetEntity, String> {

    Optional<PolicySetEntity> findByPolicyCodeAndActiveTrue(String policyCode);
}
