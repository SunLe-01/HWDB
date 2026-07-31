CREATE TABLE metadata.organizations (
    organization_id VARCHAR(64) PRIMARY KEY,
    organization_code VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    parent_organization_id VARCHAR(64),
    region_code VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_organization_parent FOREIGN KEY (parent_organization_id)
        REFERENCES metadata.organizations (organization_id)
);

CREATE TABLE metadata.users (
    user_id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    password_hash VARCHAR(128),
    status VARCHAR(16) NOT NULL,
    token_version BIGINT NOT NULL DEFAULT 1,
    authorization_version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_user_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_user_token_version CHECK (token_version > 0),
    CONSTRAINT ck_user_authorization_version CHECK (authorization_version > 0)
);

CREATE TABLE metadata.organization_memberships (
    membership_id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL UNIQUE,
    organization_id VARCHAR(64) NOT NULL,
    job_title VARCHAR(128) NOT NULL,
    CONSTRAINT fk_membership_user FOREIGN KEY (user_id) REFERENCES metadata.users (user_id),
    CONSTRAINT fk_membership_organization FOREIGN KEY (organization_id)
        REFERENCES metadata.organizations (organization_id)
);

CREATE TABLE metadata.roles (
    role_code VARCHAR(64) PRIMARY KEY,
    display_name VARCHAR(128) NOT NULL,
    description VARCHAR(512) NOT NULL
);

CREATE TABLE metadata.user_roles (
    user_id VARCHAR(64) NOT NULL,
    role_code VARCHAR(64) NOT NULL,
    PRIMARY KEY (user_id, role_code),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES metadata.users (user_id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (role_code) REFERENCES metadata.roles (role_code)
);

CREATE TABLE metadata.subject_attributes (
    attribute_id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    attribute_name VARCHAR(64) NOT NULL,
    attribute_value VARCHAR(256) NOT NULL,
    attribute_version BIGINT NOT NULL DEFAULT 1,
    CONSTRAINT uq_subject_attribute UNIQUE (user_id, attribute_name),
    CONSTRAINT fk_subject_attribute_user FOREIGN KEY (user_id)
        REFERENCES metadata.users (user_id),
    CONSTRAINT ck_subject_attribute_version CHECK (attribute_version > 0)
);

CREATE TABLE metadata.refresh_tokens (
    refresh_token_id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    token_version BIGINT NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    rotated_to_token_id VARCHAR(64),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES metadata.users (user_id),
    CONSTRAINT fk_refresh_token_rotation FOREIGN KEY (rotated_to_token_id)
        REFERENCES metadata.refresh_tokens (refresh_token_id),
    CONSTRAINT ck_refresh_token_version CHECK (token_version > 0),
    CONSTRAINT ck_refresh_token_expiry CHECK (expires_at > issued_at)
);

CREATE INDEX ix_refresh_tokens_user_active
    ON metadata.refresh_tokens (user_id, revoked_at, expires_at);

INSERT INTO metadata.organizations
    (organization_id, organization_code, display_name, parent_organization_id, region_code)
VALUES
    ('org-sales', 'SALES', '销售组织', NULL, 'GLOBAL'),
    ('org-east-sales', 'EAST_SALES', '华东销售部', 'org-sales', 'EAST'),
    ('org-south-sales', 'SOUTH_SALES', '华南销售部', 'org-sales', 'SOUTH'),
    ('org-data-governance', 'DATA_GOVERNANCE', '数据治理部', NULL, 'GLOBAL');

INSERT INTO metadata.users
    (user_id, username, display_name, password_hash, status, token_version,
     authorization_version)
VALUES
    ('usr-east-analyst', 'east_sales_analyst', '华东销售分析师', NULL, 'ACTIVE', 1, 1),
    ('usr-south-manager', 'south_region_manager', '华南区域经理', NULL, 'ACTIVE', 1, 1),
    ('usr-data-admin', 'data_admin', '数据管理员', NULL, 'ACTIVE', 1, 1);

INSERT INTO metadata.organization_memberships
    (membership_id, user_id, organization_id, job_title)
VALUES
    ('membership-east-analyst', 'usr-east-analyst', 'org-east-sales', '销售分析师'),
    ('membership-south-manager', 'usr-south-manager', 'org-south-sales', '区域经理'),
    ('membership-data-admin', 'usr-data-admin', 'org-data-governance', '数据管理员');

INSERT INTO metadata.roles (role_code, display_name, description)
VALUES
    ('SALES_ANALYST', '销售分析师', '受地域范围约束的销售分析权限'),
    ('REGION_MANAGER', '区域经理', '受地域范围约束的区域管理与导出权限'),
    ('DATA_ADMIN', '数据管理员', '受审计约束的数据治理权限');

INSERT INTO metadata.user_roles (user_id, role_code)
VALUES
    ('usr-east-analyst', 'SALES_ANALYST'),
    ('usr-south-manager', 'REGION_MANAGER'),
    ('usr-data-admin', 'DATA_ADMIN');

INSERT INTO metadata.subject_attributes
    (attribute_id, user_id, attribute_name, attribute_value, attribute_version)
VALUES
    ('attr-east-region', 'usr-east-analyst', 'region', 'EAST', 1),
    ('attr-east-clearance', 'usr-east-analyst', 'data_clearance', 'INTERNAL', 1),
    ('attr-east-department', 'usr-east-analyst', 'department', 'SALES', 1),
    ('attr-south-region', 'usr-south-manager', 'region', 'SOUTH', 1),
    ('attr-south-clearance', 'usr-south-manager', 'data_clearance', 'CONFIDENTIAL', 1),
    ('attr-south-department', 'usr-south-manager', 'department', 'SALES', 1),
    ('attr-admin-region', 'usr-data-admin', 'region', 'GLOBAL', 1),
    ('attr-admin-clearance', 'usr-data-admin', 'data_clearance', 'RESTRICTED', 1),
    ('attr-admin-department', 'usr-data-admin', 'department', 'DATA_GOVERNANCE', 1);

COMMENT ON TABLE metadata.users IS
    'Synthetic local identities; password hashes are initialized from ignored environment secrets';
COMMENT ON TABLE metadata.refresh_tokens IS
    'Rotating refresh tokens stored only as SHA-256 hashes';
