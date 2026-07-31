package com.huaweidb.identity.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface SubjectAttributeRepository extends JpaRepository<SubjectAttributeEntity, String> {

    List<SubjectAttributeEntity> findByUserIdOrderByAttributeName(String userId);
}
