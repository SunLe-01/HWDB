CREATE SCHEMA IF NOT EXISTS audit;

CREATE TABLE audit.schema_baseline (
    baseline_id SMALLINT PRIMARY KEY,
    component VARCHAR(64) NOT NULL,
    installed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_schema_baseline_singleton CHECK (baseline_id = 1)
);

INSERT INTO audit.schema_baseline (baseline_id, component)
VALUES (1, 'huaweidb-audit');

COMMENT ON TABLE audit.schema_baseline IS
    'Flyway-owned marker for the append-only HuaweiDB audit database';
