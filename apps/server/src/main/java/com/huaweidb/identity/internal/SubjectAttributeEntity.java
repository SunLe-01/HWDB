package com.huaweidb.identity.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "subject_attributes", schema = "metadata")
class SubjectAttributeEntity {

    @Id
    @Column(name = "attribute_id", nullable = false, length = 64)
    private String attributeId;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "attribute_name", nullable = false, length = 64)
    private String attributeName;

    @Column(name = "attribute_value", nullable = false, length = 256)
    private String attributeValue;

    @Column(name = "attribute_version", nullable = false)
    private long attributeVersion;

    protected SubjectAttributeEntity() {
        // Required by JPA.
    }

    String attributeName() {
        return attributeName;
    }

    String attributeValue() {
        return attributeValue;
    }
}
