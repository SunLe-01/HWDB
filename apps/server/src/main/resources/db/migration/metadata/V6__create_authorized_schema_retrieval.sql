CREATE TABLE metadata.schema_sync_runs (
    data_source_id VARCHAR(128) NOT NULL,
    semantic_model_version VARCHAR(64) NOT NULL,
    snapshot_fingerprint CHAR(64) NOT NULL,
    captured_at TIMESTAMP WITH TIME ZONE NOT NULL,
    synchronized_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    table_count INTEGER NOT NULL,
    column_count INTEGER NOT NULL,
    PRIMARY KEY (data_source_id, semantic_model_version),
    CONSTRAINT fk_schema_sync_version FOREIGN KEY (semantic_model_version)
        REFERENCES metadata.semantic_model_versions (semantic_model_version),
    CONSTRAINT ck_schema_sync_table_count CHECK (table_count >= 0),
    CONSTRAINT ck_schema_sync_column_count CHECK (column_count >= 0)
);

CREATE TABLE metadata.physical_schema_assets (
    data_source_id VARCHAR(128) NOT NULL,
    semantic_model_version VARCHAR(64) NOT NULL,
    asset_key VARCHAR(512) NOT NULL,
    asset_type VARCHAR(16) NOT NULL,
    physical_schema VARCHAR(128) NOT NULL,
    physical_table VARCHAR(128) NOT NULL,
    physical_column VARCHAR(128),
    dataset_id VARCHAR(128) NOT NULL,
    field_id VARCHAR(128),
    display_text VARCHAR(2048) NOT NULL,
    source_comment VARCHAR(512),
    index_summary VARCHAR(2048),
    embedding_vector VARCHAR(8192) NOT NULL,
    embedding_version VARCHAR(64) NOT NULL,
    asset_fingerprint CHAR(64) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (data_source_id, semantic_model_version, asset_key),
    CONSTRAINT fk_schema_asset_version FOREIGN KEY (semantic_model_version)
        REFERENCES metadata.semantic_model_versions (semantic_model_version),
    CONSTRAINT fk_schema_asset_dataset FOREIGN KEY (semantic_model_version, dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id),
    CONSTRAINT fk_schema_asset_field FOREIGN KEY (semantic_model_version, field_id)
        REFERENCES metadata.semantic_fields (semantic_model_version, field_id),
    CONSTRAINT ck_schema_asset_type CHECK (asset_type IN ('TABLE', 'COLUMN')),
    CONSTRAINT ck_schema_asset_column CHECK
        ((asset_type = 'TABLE' AND physical_column IS NULL AND field_id IS NULL)
         OR (asset_type = 'COLUMN' AND physical_column IS NOT NULL AND field_id IS NOT NULL))
);

CREATE INDEX ix_schema_asset_authorized_lookup
    ON metadata.physical_schema_assets
        (semantic_model_version, dataset_id, field_id, active);

COMMENT ON TABLE metadata.physical_schema_assets IS
    'Physical schema chunks mapped to governed semantic assets; authorization is applied before retrieval';
