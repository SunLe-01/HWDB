CREATE TABLE metadata.policy_sets (
    policy_set_id VARCHAR(64) PRIMARY KEY,
    policy_code VARCHAR(64) NOT NULL UNIQUE,
    policy_version VARCHAR(64) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE metadata.role_grants (
    grant_id VARCHAR(64) PRIMARY KEY,
    policy_set_id VARCHAR(64) NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    action_code VARCHAR(16) NOT NULL,
    resource_pattern VARCHAR(128) NOT NULL,
    effect VARCHAR(8) NOT NULL,
    CONSTRAINT fk_role_grant_policy FOREIGN KEY (policy_set_id)
        REFERENCES metadata.policy_sets (policy_set_id),
    CONSTRAINT fk_role_grant_role FOREIGN KEY (role_code) REFERENCES metadata.roles (role_code),
    CONSTRAINT ck_role_grant_action CHECK
        (action_code IN ('QUERY', 'EXPORT', 'SHARE', 'AUDIT')),
    CONSTRAINT ck_role_grant_effect CHECK (effect IN ('ALLOW', 'DENY')),
    CONSTRAINT uq_role_grant UNIQUE
        (policy_set_id, role_code, action_code, resource_pattern, effect)
);

CREATE TABLE metadata.attribute_rules (
    attribute_rule_id VARCHAR(64) PRIMARY KEY,
    policy_set_id VARCHAR(64) NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    action_code VARCHAR(16) NOT NULL,
    resource_pattern VARCHAR(128) NOT NULL,
    attribute_name VARCHAR(64) NOT NULL,
    condition_operator VARCHAR(32) NOT NULL,
    comparison_value VARCHAR(256) NOT NULL,
    effect VARCHAR(8) NOT NULL,
    CONSTRAINT fk_attribute_rule_policy FOREIGN KEY (policy_set_id)
        REFERENCES metadata.policy_sets (policy_set_id),
    CONSTRAINT fk_attribute_rule_role FOREIGN KEY (role_code)
        REFERENCES metadata.roles (role_code),
    CONSTRAINT ck_attribute_rule_action CHECK
        (action_code IN ('ANY', 'QUERY', 'EXPORT', 'SHARE', 'AUDIT')),
    CONSTRAINT ck_attribute_rule_operator CHECK
        (condition_operator IN ('EQUALS', 'CLEARANCE_AT_LEAST')),
    CONSTRAINT ck_attribute_rule_effect CHECK (effect IN ('ALLOW', 'DENY'))
);

CREATE TABLE metadata.policy_constraints (
    constraint_id VARCHAR(64) PRIMARY KEY,
    policy_set_id VARCHAR(64) NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    action_code VARCHAR(16) NOT NULL,
    resource_pattern VARCHAR(128) NOT NULL,
    constraint_type VARCHAR(32) NOT NULL,
    field_id VARCHAR(128),
    filter_operator VARCHAR(8),
    value_source VARCHAR(32),
    source_attribute VARCHAR(64),
    literal_value VARCHAR(512),
    mask_type VARCHAR(16),
    numeric_value BIGINT,
    boolean_value BOOLEAN,
    CONSTRAINT fk_policy_constraint_policy FOREIGN KEY (policy_set_id)
        REFERENCES metadata.policy_sets (policy_set_id),
    CONSTRAINT fk_policy_constraint_role FOREIGN KEY (role_code)
        REFERENCES metadata.roles (role_code),
    CONSTRAINT ck_policy_constraint_action CHECK
        (action_code IN ('ANY', 'QUERY', 'EXPORT', 'SHARE', 'AUDIT')),
    CONSTRAINT ck_policy_constraint_type CHECK
        (constraint_type IN
            ('ROW_FILTER', 'COLUMN_MASK', 'MAX_ROWS', 'MAX_COST',
             'EXPORT_ALLOWED', 'SHARE_ALLOWED')),
    CONSTRAINT ck_policy_filter_operator CHECK
        (filter_operator IS NULL OR filter_operator IN ('EQ', 'IN')),
    CONSTRAINT ck_policy_value_source CHECK
        (value_source IS NULL OR value_source IN ('LITERAL', 'SUBJECT_ATTRIBUTE')),
    CONSTRAINT ck_policy_mask_type CHECK
        (mask_type IS NULL OR mask_type IN ('LAST4', 'HASH', 'REDACT')),
    CONSTRAINT ck_policy_numeric_positive CHECK
        (numeric_value IS NULL OR numeric_value > 0)
);

CREATE INDEX ix_role_grants_evaluation
    ON metadata.role_grants (policy_set_id, role_code, action_code);
CREATE INDEX ix_attribute_rules_evaluation
    ON metadata.attribute_rules (policy_set_id, role_code, action_code);
CREATE INDEX ix_policy_constraints_evaluation
    ON metadata.policy_constraints (policy_set_id, role_code, action_code);

INSERT INTO metadata.policy_sets
    (policy_set_id, policy_code, policy_version, active)
VALUES ('policy-local-default', 'local-default', 'local-v1', TRUE);

INSERT INTO metadata.role_grants
    (grant_id, policy_set_id, role_code, action_code, resource_pattern, effect)
VALUES
    ('grant-analyst-query', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'domain:retail_sales', 'ALLOW'),
    ('grant-analyst-export-deny', 'policy-local-default', 'SALES_ANALYST',
     'EXPORT', 'domain:retail_sales', 'DENY'),
    ('grant-analyst-share-deny', 'policy-local-default', 'SALES_ANALYST',
     'SHARE', 'domain:retail_sales', 'DENY'),
    ('grant-manager-query', 'policy-local-default', 'REGION_MANAGER',
     'QUERY', 'domain:retail_sales', 'ALLOW'),
    ('grant-manager-export', 'policy-local-default', 'REGION_MANAGER',
     'EXPORT', 'domain:retail_sales', 'ALLOW'),
    ('grant-manager-share-deny', 'policy-local-default', 'REGION_MANAGER',
     'SHARE', 'domain:retail_sales', 'DENY'),
    ('grant-admin-query', 'policy-local-default', 'DATA_ADMIN',
     'QUERY', 'domain:*', 'ALLOW'),
    ('grant-admin-export', 'policy-local-default', 'DATA_ADMIN',
     'EXPORT', 'domain:*', 'ALLOW'),
    ('grant-admin-share', 'policy-local-default', 'DATA_ADMIN',
     'SHARE', 'domain:*', 'ALLOW'),
    ('grant-admin-audit', 'policy-local-default', 'DATA_ADMIN',
     'AUDIT', 'domain:governance', 'ALLOW');

INSERT INTO metadata.attribute_rules
    (attribute_rule_id, policy_set_id, role_code, action_code, resource_pattern,
     attribute_name, condition_operator, comparison_value, effect)
VALUES
    ('rule-analyst-clearance', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'domain:retail_sales', 'data_clearance',
     'CLEARANCE_AT_LEAST', 'INTERNAL', 'ALLOW'),
    ('rule-manager-clearance', 'policy-local-default', 'REGION_MANAGER',
     'ANY', 'domain:retail_sales', 'data_clearance',
     'CLEARANCE_AT_LEAST', 'CONFIDENTIAL', 'ALLOW'),
    ('rule-admin-clearance', 'policy-local-default', 'DATA_ADMIN',
     'ANY', 'domain:*', 'data_clearance',
     'CLEARANCE_AT_LEAST', 'RESTRICTED', 'ALLOW');

INSERT INTO metadata.policy_constraints
    (constraint_id, policy_set_id, role_code, action_code, resource_pattern,
     constraint_type, field_id, filter_operator, value_source, source_attribute,
     literal_value, mask_type, numeric_value, boolean_value)
VALUES
    ('constraint-analyst-region', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'ROW_FILTER', 'store.region_code', 'EQ',
     'SUBJECT_ATTRIBUTE', 'region', NULL, NULL, NULL, NULL),
    ('constraint-analyst-phone', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'COLUMN_MASK', 'customer.phone', NULL,
     NULL, NULL, NULL, 'REDACT', NULL, NULL),
    ('constraint-analyst-rows', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'MAX_ROWS', NULL, NULL,
     NULL, NULL, NULL, NULL, 1000, NULL),
    ('constraint-analyst-cost', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'MAX_COST', NULL, NULL,
     NULL, NULL, NULL, NULL, 100000, NULL),
    ('constraint-analyst-export', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'EXPORT_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, FALSE),
    ('constraint-analyst-share', 'policy-local-default', 'SALES_ANALYST', 'ANY',
     'domain:retail_sales', 'SHARE_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, FALSE),
    ('constraint-manager-region', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'ROW_FILTER', 'store.region_code', 'EQ',
     'SUBJECT_ATTRIBUTE', 'region', NULL, NULL, NULL, NULL),
    ('constraint-manager-phone', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'COLUMN_MASK', 'customer.phone', NULL,
     NULL, NULL, NULL, 'LAST4', NULL, NULL),
    ('constraint-manager-rows', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'MAX_ROWS', NULL, NULL,
     NULL, NULL, NULL, NULL, 5000, NULL),
    ('constraint-manager-cost', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'MAX_COST', NULL, NULL,
     NULL, NULL, NULL, NULL, 500000, NULL),
    ('constraint-manager-export', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'EXPORT_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, TRUE),
    ('constraint-manager-share', 'policy-local-default', 'REGION_MANAGER', 'ANY',
     'domain:retail_sales', 'SHARE_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, FALSE),
    ('constraint-admin-phone', 'policy-local-default', 'DATA_ADMIN', 'ANY',
     'domain:*', 'COLUMN_MASK', 'customer.phone', NULL,
     NULL, NULL, NULL, 'HASH', NULL, NULL),
    ('constraint-admin-rows', 'policy-local-default', 'DATA_ADMIN', 'ANY',
     'domain:*', 'MAX_ROWS', NULL, NULL,
     NULL, NULL, NULL, NULL, 10000, NULL),
    ('constraint-admin-cost', 'policy-local-default', 'DATA_ADMIN', 'ANY',
     'domain:*', 'MAX_COST', NULL, NULL,
     NULL, NULL, NULL, NULL, 1000000, NULL),
    ('constraint-admin-export', 'policy-local-default', 'DATA_ADMIN', 'ANY',
     'domain:*', 'EXPORT_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, TRUE),
    ('constraint-admin-share', 'policy-local-default', 'DATA_ADMIN', 'ANY',
     'domain:*', 'SHARE_ALLOWED', NULL, NULL,
     NULL, NULL, NULL, NULL, NULL, TRUE);

COMMENT ON TABLE metadata.attribute_rules IS
    'Restricted enum-based ABAC rules; executable expressions and SQL are forbidden';
COMMENT ON TABLE metadata.policy_constraints IS
    'Structured data constraints consumed as an AST, never as executable SQL';
