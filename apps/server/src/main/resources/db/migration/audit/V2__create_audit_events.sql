CREATE TABLE audit.audit_events (
    event_id VARCHAR(64) PRIMARY KEY,
    contract_version VARCHAR(16) NOT NULL,
    request_id VARCHAR(128) NOT NULL,
    trace_id VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    actor_id VARCHAR(128),
    outcome VARCHAR(16) NOT NULL,
    resource_type VARCHAR(64) NOT NULL,
    resource_id VARCHAR(128) NOT NULL,
    CONSTRAINT ck_audit_event_type CHECK
        (event_type IN
            ('AUTHENTICATION', 'AUTHORIZATION', 'QUERY_PLANNING',
             'QUERY_EXECUTION', 'EXPORT')),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILED'))
);

CREATE TABLE audit.audit_event_attributes (
    event_id VARCHAR(64) NOT NULL,
    attribute_name VARCHAR(64) NOT NULL,
    attribute_value VARCHAR(512) NOT NULL,
    PRIMARY KEY (event_id, attribute_name),
    CONSTRAINT fk_audit_attribute_event FOREIGN KEY (event_id)
        REFERENCES audit.audit_events (event_id)
);

CREATE INDEX ix_audit_events_request ON audit.audit_events (request_id, occurred_at);
CREATE INDEX ix_audit_events_actor ON audit.audit_events (actor_id, occurred_at);

COMMENT ON TABLE audit.audit_events IS
    'Append-only authentication and authorization audit evidence';
