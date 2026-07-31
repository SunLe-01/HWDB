package com.huaweidb.policy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "policy_constraints", schema = "metadata")
class PolicyConstraintEntity {

    @Id
    @Column(name = "constraint_id", nullable = false, length = 64)
    private String constraintId;

    @Column(name = "policy_set_id", nullable = false, length = 64)
    private String policySetId;

    @Column(name = "role_code", nullable = false, length = 64)
    private String roleCode;

    @Column(name = "action_code", nullable = false, length = 16)
    private String actionCode;

    @Column(name = "resource_pattern", nullable = false, length = 128)
    private String resourcePattern;

    @Column(name = "constraint_type", nullable = false, length = 32)
    private String constraintType;

    @Column(name = "field_id", length = 128)
    private String fieldId;

    @Column(name = "filter_operator", length = 8)
    private String filterOperator;

    @Column(name = "value_source", length = 32)
    private String valueSource;

    @Column(name = "source_attribute", length = 64)
    private String sourceAttribute;

    @Column(name = "literal_value", length = 512)
    private String literalValue;

    @Column(name = "mask_type", length = 16)
    private String maskType;

    @Column(name = "numeric_value")
    private Long numericValue;

    @Column(name = "boolean_value")
    private Boolean booleanValue;

    protected PolicyConstraintEntity() {
        // Required by JPA.
    }

    String actionCode() {
        return actionCode;
    }

    String resourcePattern() {
        return resourcePattern;
    }

    String constraintType() {
        return constraintType;
    }

    String fieldId() {
        return fieldId;
    }

    String filterOperator() {
        return filterOperator;
    }

    String valueSource() {
        return valueSource;
    }

    String sourceAttribute() {
        return sourceAttribute;
    }

    String literalValue() {
        return literalValue;
    }

    String maskType() {
        return maskType;
    }

    Long numericValue() {
        return numericValue;
    }

    Boolean booleanValue() {
        return booleanValue;
    }
}
