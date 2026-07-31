package com.huaweidb.policy.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "attribute_rules", schema = "metadata")
class AttributeRuleEntity {

    @Id
    @Column(name = "attribute_rule_id", nullable = false, length = 64)
    private String attributeRuleId;

    @Column(name = "policy_set_id", nullable = false, length = 64)
    private String policySetId;

    @Column(name = "role_code", nullable = false, length = 64)
    private String roleCode;

    @Column(name = "action_code", nullable = false, length = 16)
    private String actionCode;

    @Column(name = "resource_pattern", nullable = false, length = 128)
    private String resourcePattern;

    @Column(name = "attribute_name", nullable = false, length = 64)
    private String attributeName;

    @Column(name = "condition_operator", nullable = false, length = 32)
    private String conditionOperator;

    @Column(name = "comparison_value", nullable = false, length = 256)
    private String comparisonValue;

    @Column(nullable = false, length = 8)
    private String effect;

    protected AttributeRuleEntity() {
        // Required by JPA.
    }

    String actionCode() {
        return actionCode;
    }

    String resourcePattern() {
        return resourcePattern;
    }

    String attributeName() {
        return attributeName;
    }

    String conditionOperator() {
        return conditionOperator;
    }

    String comparisonValue() {
        return comparisonValue;
    }

    String effect() {
        return effect;
    }
}
