ALTER TABLE audit.audit_events DROP CONSTRAINT ck_audit_event_type;

ALTER TABLE audit.audit_events ADD CONSTRAINT ck_audit_event_type CHECK
    (event_type IN
        ('AUTHENTICATION', 'AUTHORIZATION', 'SCHEMA_RETRIEVAL',
         'MODEL_INVOCATION', 'QUERY_IR_VALIDATION', 'QUERY_PLANNING',
         'SQL_POLICY', 'QUERY_EXECUTION', 'QUERY_ORCHESTRATION',
         'RESULT_ACCESS', 'EXPORT'));

CREATE INDEX ix_audit_events_trace ON audit.audit_events (trace_id, occurred_at);
CREATE INDEX ix_audit_events_type_outcome
    ON audit.audit_events (event_type, outcome, occurred_at);

COMMENT ON TABLE audit.audit_events IS
    'Append-only, retention-managed security and query lifecycle evidence';
