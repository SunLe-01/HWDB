CREATE SCHEMA IF NOT EXISTS metadata;

CREATE TABLE metadata.schema_baseline (
    baseline_id SMALLINT PRIMARY KEY,
    component VARCHAR(64) NOT NULL,
    installed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_schema_baseline_singleton CHECK (baseline_id = 1)
);

INSERT INTO metadata.schema_baseline (baseline_id, component)
VALUES (1, 'huaweidb-metadata');

COMMENT ON TABLE metadata.schema_baseline IS
    'Flyway-owned marker for the HuaweiDB metadata database';
