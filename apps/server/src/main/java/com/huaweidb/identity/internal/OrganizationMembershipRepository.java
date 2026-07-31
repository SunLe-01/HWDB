package com.huaweidb.identity.internal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface OrganizationMembershipRepository
        extends JpaRepository<OrganizationMembershipEntity, String> {

    Optional<OrganizationMembershipEntity> findByUserId(String userId);
}
