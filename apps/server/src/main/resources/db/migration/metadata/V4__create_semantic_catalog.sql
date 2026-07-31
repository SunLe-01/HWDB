CREATE TABLE metadata.semantic_domains (
    domain_id VARCHAR(128) PRIMARY KEY,
    display_name VARCHAR(128) NOT NULL,
    description VARCHAR(512) NOT NULL,
    owner_id VARCHAR(128) NOT NULL,
    classification VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    CONSTRAINT ck_semantic_domain_classification CHECK
        (classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED')),
    CONSTRAINT ck_semantic_domain_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE TABLE metadata.semantic_model_versions (
    semantic_model_version VARCHAR(64) PRIMARY KEY,
    domain_id VARCHAR(128) NOT NULL,
    semantic_version VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_semantic_version_domain FOREIGN KEY (domain_id)
        REFERENCES metadata.semantic_domains (domain_id),
    CONSTRAINT ck_semantic_version_status CHECK
        (status IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    CONSTRAINT ck_semantic_published_at CHECK
        ((status = 'DRAFT' AND published_at IS NULL)
         OR (status IN ('PUBLISHED', 'RETIRED') AND published_at IS NOT NULL)),
    CONSTRAINT uq_semantic_version UNIQUE (domain_id, semantic_version)
);

CREATE TABLE metadata.semantic_datasets (
    semantic_model_version VARCHAR(64) NOT NULL,
    dataset_id VARCHAR(128) NOT NULL,
    domain_id VARCHAR(128) NOT NULL,
    dataset_type VARCHAR(16) NOT NULL,
    physical_catalog VARCHAR(128) NOT NULL,
    physical_schema VARCHAR(128) NOT NULL,
    physical_object VARCHAR(128) NOT NULL,
    quality_status VARCHAR(16) NOT NULL,
    refresh_status VARCHAR(16) NOT NULL,
    owner_id VARCHAR(128) NOT NULL,
    classification VARCHAR(16) NOT NULL,
    PRIMARY KEY (semantic_model_version, dataset_id),
    CONSTRAINT fk_semantic_dataset_version FOREIGN KEY (semantic_model_version)
        REFERENCES metadata.semantic_model_versions (semantic_model_version),
    CONSTRAINT fk_semantic_dataset_domain FOREIGN KEY (domain_id)
        REFERENCES metadata.semantic_domains (domain_id),
    CONSTRAINT ck_semantic_dataset_type CHECK
        (dataset_type IN ('FACT', 'DIMENSION', 'BRIDGE')),
    CONSTRAINT ck_semantic_dataset_quality CHECK
        (quality_status IN ('VERIFIED', 'WARNING', 'FAILED')),
    CONSTRAINT ck_semantic_dataset_refresh CHECK
        (refresh_status IN ('CURRENT', 'STALE', 'FAILED')),
    CONSTRAINT ck_semantic_dataset_classification CHECK
        (classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED')),
    CONSTRAINT uq_semantic_physical_object UNIQUE
        (semantic_model_version, physical_catalog, physical_schema, physical_object)
);

CREATE TABLE metadata.semantic_fields (
    semantic_model_version VARCHAR(64) NOT NULL,
    field_id VARCHAR(128) NOT NULL,
    dataset_id VARCHAR(128) NOT NULL,
    physical_column VARCHAR(128) NOT NULL,
    data_type VARCHAR(16) NOT NULL,
    nullable BOOLEAN NOT NULL,
    classification VARCHAR(16) NOT NULL,
    PRIMARY KEY (semantic_model_version, field_id),
    CONSTRAINT fk_semantic_field_dataset FOREIGN KEY (semantic_model_version, dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id),
    CONSTRAINT ck_semantic_field_type CHECK
        (data_type IN ('STRING', 'INTEGER', 'DECIMAL', 'DATE', 'TIMESTAMP', 'BOOLEAN')),
    CONSTRAINT ck_semantic_field_classification CHECK
        (classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED')),
    CONSTRAINT uq_semantic_physical_column UNIQUE
        (semantic_model_version, dataset_id, physical_column)
);

CREATE TABLE metadata.semantic_enum_sets (
    semantic_model_version VARCHAR(64) NOT NULL,
    enum_set_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    PRIMARY KEY (semantic_model_version, enum_set_id),
    CONSTRAINT fk_semantic_enum_version FOREIGN KEY (semantic_model_version)
        REFERENCES metadata.semantic_model_versions (semantic_model_version)
);

CREATE TABLE metadata.semantic_enum_values (
    semantic_model_version VARCHAR(64) NOT NULL,
    enum_set_id VARCHAR(128) NOT NULL,
    enum_value VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    sort_order INTEGER NOT NULL,
    PRIMARY KEY (semantic_model_version, enum_set_id, enum_value),
    CONSTRAINT fk_semantic_enum_value_set FOREIGN KEY
        (semantic_model_version, enum_set_id)
        REFERENCES metadata.semantic_enum_sets (semantic_model_version, enum_set_id),
    CONSTRAINT ck_semantic_enum_sort CHECK (sort_order >= 0)
);

CREATE TABLE metadata.semantic_dimensions (
    semantic_model_version VARCHAR(64) NOT NULL,
    dimension_id VARCHAR(128) NOT NULL,
    domain_id VARCHAR(128) NOT NULL,
    dataset_id VARCHAR(128) NOT NULL,
    field_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    data_type VARCHAR(16) NOT NULL,
    enum_set_id VARCHAR(128),
    time_dimension BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(16) NOT NULL,
    classification VARCHAR(16) NOT NULL,
    PRIMARY KEY (semantic_model_version, dimension_id),
    CONSTRAINT fk_semantic_dimension_field FOREIGN KEY (semantic_model_version, field_id)
        REFERENCES metadata.semantic_fields (semantic_model_version, field_id),
    CONSTRAINT fk_semantic_dimension_enum FOREIGN KEY (semantic_model_version, enum_set_id)
        REFERENCES metadata.semantic_enum_sets (semantic_model_version, enum_set_id),
    CONSTRAINT ck_semantic_dimension_type CHECK
        (data_type IN ('STRING', 'INTEGER', 'DECIMAL', 'DATE', 'TIMESTAMP', 'BOOLEAN')),
    CONSTRAINT ck_semantic_dimension_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_semantic_dimension_classification CHECK
        (classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED'))
);

CREATE TABLE metadata.semantic_metrics (
    semantic_model_version VARCHAR(64) NOT NULL,
    metric_id VARCHAR(128) NOT NULL,
    domain_id VARCHAR(128) NOT NULL,
    dataset_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    description VARCHAR(512) NOT NULL,
    data_type VARCHAR(16) NOT NULL,
    aggregation VARCHAR(32) NOT NULL,
    unit VARCHAR(32) NOT NULL,
    default_time_dimension_id VARCHAR(128),
    root_formula_node_id VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL,
    classification VARCHAR(16) NOT NULL,
    PRIMARY KEY (semantic_model_version, metric_id),
    CONSTRAINT fk_semantic_metric_dataset FOREIGN KEY (semantic_model_version, dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id),
    CONSTRAINT fk_semantic_metric_time_dimension FOREIGN KEY
        (semantic_model_version, default_time_dimension_id)
        REFERENCES metadata.semantic_dimensions (semantic_model_version, dimension_id),
    CONSTRAINT ck_semantic_metric_type CHECK
        (data_type IN ('STRING', 'INTEGER', 'DECIMAL', 'DATE', 'TIMESTAMP', 'BOOLEAN')),
    CONSTRAINT ck_semantic_metric_aggregation CHECK
        (aggregation IN ('SUM', 'COUNT', 'COUNT_DISTINCT', 'AVERAGE', 'DERIVED')),
    CONSTRAINT ck_semantic_metric_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_semantic_metric_classification CHECK
        (classification IN ('PUBLIC', 'INTERNAL', 'CONFIDENTIAL', 'RESTRICTED'))
);

CREATE TABLE metadata.semantic_metric_formula_nodes (
    semantic_model_version VARCHAR(64) NOT NULL,
    metric_id VARCHAR(128) NOT NULL,
    node_id VARCHAR(128) NOT NULL,
    node_type VARCHAR(24) NOT NULL,
    field_id VARCHAR(128),
    referenced_metric_id VARCHAR(128),
    constant_value NUMERIC(38, 12),
    aggregate_function VARCHAR(24),
    left_node_id VARCHAR(128),
    right_node_id VARCHAR(128),
    PRIMARY KEY (semantic_model_version, metric_id, node_id),
    CONSTRAINT fk_semantic_formula_metric FOREIGN KEY (semantic_model_version, metric_id)
        REFERENCES metadata.semantic_metrics (semantic_model_version, metric_id),
    CONSTRAINT ck_semantic_formula_type CHECK
        (node_type IN
            ('FIELD', 'METRIC', 'CONSTANT', 'AGGREGATE',
             'ADD', 'SUBTRACT', 'MULTIPLY', 'DIVIDE')),
    CONSTRAINT ck_semantic_formula_aggregate CHECK
        (aggregate_function IS NULL
         OR aggregate_function IN ('SUM', 'COUNT', 'COUNT_DISTINCT', 'AVERAGE')),
    CONSTRAINT ck_semantic_formula_shape CHECK
        ((node_type = 'FIELD' AND field_id IS NOT NULL
          AND referenced_metric_id IS NULL AND constant_value IS NULL)
         OR (node_type = 'METRIC' AND referenced_metric_id IS NOT NULL
             AND field_id IS NULL AND constant_value IS NULL)
         OR (node_type = 'CONSTANT' AND constant_value IS NOT NULL
             AND field_id IS NULL AND referenced_metric_id IS NULL)
         OR (node_type = 'AGGREGATE' AND aggregate_function IS NOT NULL
             AND left_node_id IS NOT NULL)
         OR (node_type IN ('ADD', 'SUBTRACT', 'MULTIPLY', 'DIVIDE')
             AND left_node_id IS NOT NULL AND right_node_id IS NOT NULL))
);

CREATE TABLE metadata.semantic_metric_dimensions (
    semantic_model_version VARCHAR(64) NOT NULL,
    metric_id VARCHAR(128) NOT NULL,
    dimension_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (semantic_model_version, metric_id, dimension_id),
    CONSTRAINT fk_semantic_metric_dimension_metric FOREIGN KEY
        (semantic_model_version, metric_id)
        REFERENCES metadata.semantic_metrics (semantic_model_version, metric_id),
    CONSTRAINT fk_semantic_metric_dimension_dimension FOREIGN KEY
        (semantic_model_version, dimension_id)
        REFERENCES metadata.semantic_dimensions (semantic_model_version, dimension_id)
);

CREATE TABLE metadata.semantic_metric_datasets (
    semantic_model_version VARCHAR(64) NOT NULL,
    metric_id VARCHAR(128) NOT NULL,
    dataset_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (semantic_model_version, metric_id, dataset_id),
    CONSTRAINT fk_semantic_metric_dataset_metric FOREIGN KEY
        (semantic_model_version, metric_id)
        REFERENCES metadata.semantic_metrics (semantic_model_version, metric_id),
    CONSTRAINT fk_semantic_metric_dataset_dataset FOREIGN KEY
        (semantic_model_version, dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id)
);

CREATE TABLE metadata.semantic_terms (
    semantic_model_version VARCHAR(64) NOT NULL,
    term_id VARCHAR(128) NOT NULL,
    term VARCHAR(128) NOT NULL,
    asset_type VARCHAR(16) NOT NULL,
    asset_id VARCHAR(128) NOT NULL,
    PRIMARY KEY (semantic_model_version, term_id),
    CONSTRAINT fk_semantic_term_version FOREIGN KEY (semantic_model_version)
        REFERENCES metadata.semantic_model_versions (semantic_model_version),
    CONSTRAINT ck_semantic_term_asset_type CHECK
        (asset_type IN ('DOMAIN', 'METRIC', 'DIMENSION')),
    CONSTRAINT uq_semantic_term UNIQUE (semantic_model_version, term, asset_id)
);

CREATE TABLE metadata.semantic_joins (
    semantic_model_version VARCHAR(64) NOT NULL,
    join_id VARCHAR(128) NOT NULL,
    left_dataset_id VARCHAR(128) NOT NULL,
    left_field_id VARCHAR(128) NOT NULL,
    right_dataset_id VARCHAR(128) NOT NULL,
    right_field_id VARCHAR(128) NOT NULL,
    cardinality VARCHAR(24) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (semantic_model_version, join_id),
    CONSTRAINT fk_semantic_join_left_dataset FOREIGN KEY
        (semantic_model_version, left_dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id),
    CONSTRAINT fk_semantic_join_right_dataset FOREIGN KEY
        (semantic_model_version, right_dataset_id)
        REFERENCES metadata.semantic_datasets (semantic_model_version, dataset_id),
    CONSTRAINT fk_semantic_join_left_field FOREIGN KEY
        (semantic_model_version, left_field_id)
        REFERENCES metadata.semantic_fields (semantic_model_version, field_id),
    CONSTRAINT fk_semantic_join_right_field FOREIGN KEY
        (semantic_model_version, right_field_id)
        REFERENCES metadata.semantic_fields (semantic_model_version, field_id),
    CONSTRAINT ck_semantic_join_cardinality CHECK
        (cardinality IN
            ('ONE_TO_ONE', 'ONE_TO_ZERO_OR_ONE', 'ONE_TO_MANY',
             'MANY_TO_ONE', 'MANY_TO_MANY')),
    CONSTRAINT ck_semantic_join_not_self CHECK (left_dataset_id <> right_dataset_id),
    CONSTRAINT uq_semantic_join_edge UNIQUE
        (semantic_model_version, left_dataset_id, right_dataset_id)
);

CREATE INDEX ix_semantic_metric_domain
    ON metadata.semantic_metrics (semantic_model_version, domain_id, status);
CREATE INDEX ix_semantic_dimension_domain
    ON metadata.semantic_dimensions (semantic_model_version, domain_id, status);
CREATE INDEX ix_semantic_join_left
    ON metadata.semantic_joins (semantic_model_version, left_dataset_id, enabled);
CREATE INDEX ix_semantic_join_right
    ON metadata.semantic_joins (semantic_model_version, right_dataset_id, enabled);

CREATE FUNCTION metadata.reject_published_semantic_asset_change()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    version_status VARCHAR(16);
BEGIN
    SELECT status INTO version_status
    FROM metadata.semantic_model_versions
    WHERE semantic_model_version = OLD.semantic_model_version;
    IF version_status IN ('PUBLISHED', 'RETIRED') THEN
        RAISE EXCEPTION 'Published semantic assets are immutable';
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

CREATE FUNCTION metadata.guard_semantic_version_change()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' AND OLD.status IN ('PUBLISHED', 'RETIRED') THEN
        RAISE EXCEPTION 'Published semantic versions cannot be deleted';
    END IF;
    IF TG_OP = 'UPDATE' AND OLD.status IN ('PUBLISHED', 'RETIRED') THEN
        IF NOT (OLD.status = 'PUBLISHED' AND NEW.status = 'RETIRED'
                AND NEW.semantic_model_version = OLD.semantic_model_version
                AND NEW.domain_id = OLD.domain_id
                AND NEW.semantic_version = OLD.semantic_version
                AND NEW.created_at = OLD.created_at
                AND NEW.published_at = OLD.published_at) THEN
            RAISE EXCEPTION 'Published semantic versions are immutable';
        END IF;
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

CREATE TRIGGER trg_semantic_version_immutable
BEFORE UPDATE OR DELETE ON metadata.semantic_model_versions
FOR EACH ROW EXECUTE FUNCTION metadata.guard_semantic_version_change();

DO $$
DECLARE
    table_name TEXT;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'semantic_datasets', 'semantic_fields', 'semantic_enum_sets',
        'semantic_enum_values', 'semantic_dimensions', 'semantic_metrics',
        'semantic_metric_formula_nodes', 'semantic_metric_dimensions',
        'semantic_metric_datasets',
        'semantic_terms', 'semantic_joins'
    ]
    LOOP
        EXECUTE format(
            'CREATE TRIGGER trg_%I_immutable BEFORE UPDATE OR DELETE ON metadata.%I '
            || 'FOR EACH ROW EXECUTE FUNCTION metadata.reject_published_semantic_asset_change()',
            table_name,
            table_name);
    END LOOP;
END;
$$;

INSERT INTO metadata.semantic_domains
    (domain_id, display_name, description, owner_id, classification, status)
VALUES
    ('retail_sales', '零售销售', '订单、商品、客户、退款和区域销售分析域',
     'data-owner-retail-sales', 'INTERNAL', 'ACTIVE');

INSERT INTO metadata.semantic_model_versions
    (semantic_model_version, domain_id, semantic_version, status, published_at)
VALUES ('retail-sales-v1', 'retail_sales', '1.0.0', 'DRAFT', NULL);

INSERT INTO metadata.semantic_datasets
    (semantic_model_version, dataset_id, domain_id, dataset_type,
     physical_catalog, physical_schema, physical_object, quality_status,
     refresh_status, owner_id, classification)
VALUES
    ('retail-sales-v1', 'dataset:sales_orders', 'retail_sales', 'FACT',
     'mysql', 'dbgpt_retail_analytics', 'sales_orders', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:sales_order_items', 'retail_sales', 'FACT',
     'mysql', 'dbgpt_retail_analytics', 'sales_order_items', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:customers', 'retail_sales', 'DIMENSION',
     'mysql', 'dbgpt_retail_analytics', 'customers', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:regions', 'retail_sales', 'DIMENSION',
     'mysql', 'dbgpt_retail_analytics', 'regions', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:products', 'retail_sales', 'DIMENSION',
     'mysql', 'dbgpt_retail_analytics', 'products', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:product_categories', 'retail_sales', 'DIMENSION',
     'mysql', 'dbgpt_retail_analytics', 'product_categories', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL'),
    ('retail-sales-v1', 'dataset:suppliers', 'retail_sales', 'DIMENSION',
     'mysql', 'dbgpt_retail_analytics', 'suppliers', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'CONFIDENTIAL'),
    ('retail-sales-v1', 'dataset:order_returns', 'retail_sales', 'FACT',
     'mysql', 'dbgpt_retail_analytics', 'order_returns', 'VERIFIED', 'CURRENT',
     'data-owner-retail-sales', 'INTERNAL');

INSERT INTO metadata.semantic_fields
    (semantic_model_version, field_id, dataset_id, physical_column,
     data_type, nullable, classification)
VALUES
    ('retail-sales-v1', 'field:sales_orders.order_id', 'dataset:sales_orders',
     'order_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:sales_orders.customer_id', 'dataset:sales_orders',
     'customer_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:sales_orders.ordered_at', 'dataset:sales_orders',
     'ordered_at', 'TIMESTAMP', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:sales_orders.grand_total', 'dataset:sales_orders',
     'grand_total', 'DECIMAL', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:sales_order_items.order_id', 'dataset:sales_order_items',
     'order_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:sales_order_items.product_id', 'dataset:sales_order_items',
     'product_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:sales_order_items.quantity', 'dataset:sales_order_items',
     'quantity', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:sales_order_items.line_subtotal', 'dataset:sales_order_items',
     'line_subtotal', 'DECIMAL', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:customers.customer_id', 'dataset:customers',
     'customer_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:customers.region_id', 'dataset:customers',
     'region_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:customers.customer_tier', 'dataset:customers',
     'customer_tier', 'STRING', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:regions.region_id', 'dataset:regions',
     'region_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:regions.region_code', 'dataset:regions',
     'region_code', 'STRING', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:products.product_id', 'dataset:products',
     'product_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:products.category_id', 'dataset:products',
     'category_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:products.supplier_id', 'dataset:products',
     'supplier_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:products.product_name', 'dataset:products',
     'product_name', 'STRING', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:products.unit_cost', 'dataset:products',
     'unit_cost', 'DECIMAL', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:product_categories.category_id', 'dataset:product_categories',
     'category_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:product_categories.category_name', 'dataset:product_categories',
     'category_name', 'STRING', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:suppliers.supplier_id', 'dataset:suppliers',
     'supplier_id', 'INTEGER', FALSE, 'CONFIDENTIAL'),
    ('retail-sales-v1', 'field:order_returns.return_id', 'dataset:order_returns',
     'return_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:order_returns.order_id', 'dataset:order_returns',
     'order_id', 'INTEGER', FALSE, 'INTERNAL'),
    ('retail-sales-v1', 'field:order_returns.refund_amount', 'dataset:order_returns',
     'refund_amount', 'DECIMAL', FALSE, 'INTERNAL');

INSERT INTO metadata.semantic_enum_sets
    (semantic_model_version, enum_set_id, display_name)
VALUES ('retail-sales-v1', 'enum:customer_tier', '客户等级');

INSERT INTO metadata.semantic_enum_values
    (semantic_model_version, enum_set_id, enum_value, display_name, sort_order)
VALUES
    ('retail-sales-v1', 'enum:customer_tier', 'STANDARD', '标准', 10),
    ('retail-sales-v1', 'enum:customer_tier', 'SILVER', '银卡', 20),
    ('retail-sales-v1', 'enum:customer_tier', 'GOLD', '金卡', 30),
    ('retail-sales-v1', 'enum:customer_tier', 'PLATINUM', '白金', 40);

INSERT INTO metadata.semantic_dimensions
    (semantic_model_version, dimension_id, domain_id, dataset_id, field_id,
     display_name, data_type, enum_set_id, time_dimension, status, classification)
VALUES
    ('retail-sales-v1', 'dimension:order_date', 'retail_sales',
     'dataset:sales_orders', 'field:sales_orders.ordered_at', '下单日期',
     'TIMESTAMP', NULL, TRUE, 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'dimension:customer_region', 'retail_sales',
     'dataset:regions', 'field:regions.region_code', '客户区域',
     'STRING', NULL, FALSE, 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'dimension:customer_tier', 'retail_sales',
     'dataset:customers', 'field:customers.customer_tier', '客户等级',
     'STRING', 'enum:customer_tier', FALSE, 'ACTIVE', 'CONFIDENTIAL'),
    ('retail-sales-v1', 'dimension:product', 'retail_sales',
     'dataset:products', 'field:products.product_name', '商品',
     'STRING', NULL, FALSE, 'ACTIVE', 'CONFIDENTIAL'),
    ('retail-sales-v1', 'dimension:product_category', 'retail_sales',
     'dataset:product_categories', 'field:product_categories.category_name', '商品分类',
     'STRING', NULL, FALSE, 'ACTIVE', 'INTERNAL');

INSERT INTO metadata.semantic_metrics
    (semantic_model_version, metric_id, domain_id, dataset_id, display_name,
     description, data_type, aggregation, unit, default_time_dimension_id,
     root_formula_node_id, status, classification)
VALUES
    ('retail-sales-v1', 'metric:sales_amount', 'retail_sales', 'dataset:sales_orders',
     '销售额', '订单应付总额之和', 'DECIMAL', 'SUM', 'CNY',
     'dimension:order_date', 'sales-root', 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'metric:order_count', 'retail_sales', 'dataset:sales_orders',
     '订单数', '去重订单数量', 'INTEGER', 'COUNT_DISTINCT', 'COUNT',
     'dimension:order_date', 'orders-root', 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'metric:average_order_value', 'retail_sales', 'dataset:sales_orders',
     '客单价', '销售额除以订单数', 'DECIMAL', 'DERIVED', 'CNY',
     'dimension:order_date', 'aov-root', 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'metric:refund_amount', 'retail_sales', 'dataset:order_returns',
     '退款额', '退款金额之和', 'DECIMAL', 'SUM', 'CNY',
     'dimension:order_date', 'refund-root', 'ACTIVE', 'INTERNAL'),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'retail_sales',
     'dataset:sales_order_items', '毛利额', '商品行收入减去商品成本',
     'DECIMAL', 'DERIVED', 'CNY', 'dimension:order_date', 'profit-root',
     'ACTIVE', 'CONFIDENTIAL'),
    ('retail-sales-v1', 'metric:gross_margin', 'retail_sales',
     'dataset:sales_order_items', '毛利率', '毛利额除以销售额',
     'DECIMAL', 'DERIVED', 'PERCENT', 'dimension:order_date', 'margin-root',
     'ACTIVE', 'CONFIDENTIAL');

INSERT INTO metadata.semantic_metric_formula_nodes
    (semantic_model_version, metric_id, node_id, node_type, field_id,
     referenced_metric_id, constant_value, aggregate_function,
     left_node_id, right_node_id)
VALUES
    ('retail-sales-v1', 'metric:sales_amount', 'sales-field', 'FIELD',
     'field:sales_orders.grand_total', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:sales_amount', 'sales-root', 'AGGREGATE',
     NULL, NULL, NULL, 'SUM', 'sales-field', NULL),
    ('retail-sales-v1', 'metric:order_count', 'orders-field', 'FIELD',
     'field:sales_orders.order_id', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:order_count', 'orders-root', 'AGGREGATE',
     NULL, NULL, NULL, 'COUNT_DISTINCT', 'orders-field', NULL),
    ('retail-sales-v1', 'metric:average_order_value', 'aov-sales', 'METRIC',
     NULL, 'metric:sales_amount', NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:average_order_value', 'aov-orders', 'METRIC',
     NULL, 'metric:order_count', NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:average_order_value', 'aov-root', 'DIVIDE',
     NULL, NULL, NULL, NULL, 'aov-sales', 'aov-orders'),
    ('retail-sales-v1', 'metric:refund_amount', 'refund-field', 'FIELD',
     'field:order_returns.refund_amount', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:refund_amount', 'refund-root', 'AGGREGATE',
     NULL, NULL, NULL, 'SUM', 'refund-field', NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-revenue-field', 'FIELD',
     'field:sales_order_items.line_subtotal', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-revenue', 'AGGREGATE',
     NULL, NULL, NULL, 'SUM', 'profit-revenue-field', NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-quantity', 'FIELD',
     'field:sales_order_items.quantity', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-unit-cost', 'FIELD',
     'field:products.unit_cost', NULL, NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-cost-row', 'MULTIPLY',
     NULL, NULL, NULL, NULL, 'profit-quantity', 'profit-unit-cost'),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-cost', 'AGGREGATE',
     NULL, NULL, NULL, 'SUM', 'profit-cost-row', NULL),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'profit-root', 'SUBTRACT',
     NULL, NULL, NULL, NULL, 'profit-revenue', 'profit-cost'),
    ('retail-sales-v1', 'metric:gross_margin', 'margin-profit', 'METRIC',
     NULL, 'metric:gross_profit_amount', NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:gross_margin', 'margin-sales', 'METRIC',
     NULL, 'metric:sales_amount', NULL, NULL, NULL, NULL),
    ('retail-sales-v1', 'metric:gross_margin', 'margin-root', 'DIVIDE',
     NULL, NULL, NULL, NULL, 'margin-profit', 'margin-sales');

INSERT INTO metadata.semantic_metric_dimensions
    (semantic_model_version, metric_id, dimension_id)
SELECT 'retail-sales-v1', metric_id, dimension_id
FROM (VALUES
    ('metric:sales_amount'), ('metric:order_count'), ('metric:average_order_value'),
    ('metric:refund_amount'), ('metric:gross_profit_amount'), ('metric:gross_margin')
) AS metrics(metric_id)
CROSS JOIN (VALUES
    ('dimension:order_date'), ('dimension:customer_region'),
    ('dimension:customer_tier'), ('dimension:product'),
    ('dimension:product_category')
) AS dimensions(dimension_id);

INSERT INTO metadata.semantic_metric_datasets
    (semantic_model_version, metric_id, dataset_id)
VALUES
    ('retail-sales-v1', 'metric:sales_amount', 'dataset:sales_orders'),
    ('retail-sales-v1', 'metric:order_count', 'dataset:sales_orders'),
    ('retail-sales-v1', 'metric:average_order_value', 'dataset:sales_orders'),
    ('retail-sales-v1', 'metric:refund_amount', 'dataset:order_returns'),
    ('retail-sales-v1', 'metric:refund_amount', 'dataset:sales_orders'),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'dataset:sales_order_items'),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'dataset:products'),
    ('retail-sales-v1', 'metric:gross_profit_amount', 'dataset:sales_orders'),
    ('retail-sales-v1', 'metric:gross_margin', 'dataset:sales_order_items'),
    ('retail-sales-v1', 'metric:gross_margin', 'dataset:products'),
    ('retail-sales-v1', 'metric:gross_margin', 'dataset:sales_orders');

INSERT INTO metadata.semantic_terms
    (semantic_model_version, term_id, term, asset_type, asset_id)
VALUES
    ('retail-sales-v1', 'term:sales', '销售额', 'METRIC', 'metric:sales_amount'),
    ('retail-sales-v1', 'term:revenue', '营收', 'METRIC', 'metric:sales_amount'),
    ('retail-sales-v1', 'term:orders', '订单量', 'METRIC', 'metric:order_count'),
    ('retail-sales-v1', 'term:aov', '客单价', 'METRIC', 'metric:average_order_value'),
    ('retail-sales-v1', 'term:refund', '退款额', 'METRIC', 'metric:refund_amount'),
    ('retail-sales-v1', 'term:profit', '毛利额', 'METRIC', 'metric:gross_profit_amount'),
    ('retail-sales-v1', 'term:margin', '毛利率', 'METRIC', 'metric:gross_margin'),
    ('retail-sales-v1', 'term:region', '区域', 'DIMENSION', 'dimension:customer_region'),
    ('retail-sales-v1', 'term:category', '品类', 'DIMENSION', 'dimension:product_category');

INSERT INTO metadata.semantic_joins
    (semantic_model_version, join_id, left_dataset_id, left_field_id,
     right_dataset_id, right_field_id, cardinality, enabled)
VALUES
    ('retail-sales-v1', 'join:orders-customers', 'dataset:sales_orders',
     'field:sales_orders.customer_id', 'dataset:customers',
     'field:customers.customer_id', 'MANY_TO_ONE', TRUE),
    ('retail-sales-v1', 'join:customers-regions', 'dataset:customers',
     'field:customers.region_id', 'dataset:regions',
     'field:regions.region_id', 'MANY_TO_ONE', TRUE),
    ('retail-sales-v1', 'join:orders-items', 'dataset:sales_orders',
     'field:sales_orders.order_id', 'dataset:sales_order_items',
     'field:sales_order_items.order_id', 'ONE_TO_MANY', TRUE),
    ('retail-sales-v1', 'join:items-products', 'dataset:sales_order_items',
     'field:sales_order_items.product_id', 'dataset:products',
     'field:products.product_id', 'MANY_TO_ONE', TRUE),
    ('retail-sales-v1', 'join:products-categories', 'dataset:products',
     'field:products.category_id', 'dataset:product_categories',
     'field:product_categories.category_id', 'MANY_TO_ONE', TRUE),
    ('retail-sales-v1', 'join:products-suppliers', 'dataset:products',
     'field:products.supplier_id', 'dataset:suppliers',
     'field:suppliers.supplier_id', 'MANY_TO_ONE', TRUE),
    ('retail-sales-v1', 'join:orders-returns', 'dataset:sales_orders',
     'field:sales_orders.order_id', 'dataset:order_returns',
     'field:order_returns.order_id', 'ONE_TO_ZERO_OR_ONE', TRUE);

UPDATE metadata.semantic_model_versions
SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP
WHERE semantic_model_version = 'retail-sales-v1';

INSERT INTO metadata.role_grants
    (grant_id, policy_set_id, role_code, action_code, resource_pattern, effect)
VALUES
    ('grant-analyst-query-metric', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'metric:*', 'ALLOW'),
    ('grant-analyst-query-dimension', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'dimension:*', 'ALLOW'),
    ('grant-manager-query-metric', 'policy-local-default', 'REGION_MANAGER',
     'QUERY', 'metric:*', 'ALLOW'),
    ('grant-manager-query-dimension', 'policy-local-default', 'REGION_MANAGER',
     'QUERY', 'dimension:*', 'ALLOW'),
    ('grant-admin-query-metric', 'policy-local-default', 'DATA_ADMIN',
     'QUERY', 'metric:*', 'ALLOW'),
    ('grant-admin-query-dimension', 'policy-local-default', 'DATA_ADMIN',
     'QUERY', 'dimension:*', 'ALLOW');

INSERT INTO metadata.attribute_rules
    (attribute_rule_id, policy_set_id, role_code, action_code, resource_pattern,
     attribute_name, condition_operator, comparison_value, effect)
VALUES
    ('rule-analyst-metric-clearance', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'metric:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'INTERNAL', 'ALLOW'),
    ('rule-analyst-dimension-clearance', 'policy-local-default', 'SALES_ANALYST',
     'QUERY', 'dimension:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'INTERNAL', 'ALLOW'),
    ('rule-manager-metric-clearance', 'policy-local-default', 'REGION_MANAGER',
     'QUERY', 'metric:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'CONFIDENTIAL', 'ALLOW'),
    ('rule-manager-dimension-clearance', 'policy-local-default', 'REGION_MANAGER',
     'QUERY', 'dimension:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'CONFIDENTIAL', 'ALLOW'),
    ('rule-admin-metric-clearance', 'policy-local-default', 'DATA_ADMIN',
     'QUERY', 'metric:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'RESTRICTED', 'ALLOW'),
    ('rule-admin-dimension-clearance', 'policy-local-default', 'DATA_ADMIN',
     'QUERY', 'dimension:*', 'data_clearance', 'CLEARANCE_AT_LEAST', 'RESTRICTED', 'ALLOW');

UPDATE metadata.policy_sets
SET policy_version = 'local-v2'
WHERE policy_set_id = 'policy-local-default';

COMMENT ON TABLE metadata.semantic_metric_formula_nodes IS
    'Restricted metric formula AST; executable SQL and script expressions are forbidden';
COMMENT ON TABLE metadata.semantic_joins IS
    'Versioned allowlisted Join Graph consumed as the only compiler join source';
