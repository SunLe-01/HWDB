DROP TRIGGER trg_semantic_fields_immutable ON metadata.semantic_fields;

UPDATE metadata.semantic_fields
SET classification = 'INTERNAL'
WHERE semantic_model_version = 'retail-sales-v1'
  AND field_id IN (
      'field:sales_orders.customer_id',
      'field:customers.customer_id',
      'field:customers.region_id',
      'field:regions.region_id'
  );

CREATE TRIGGER trg_semantic_fields_immutable
BEFORE UPDATE OR DELETE ON metadata.semantic_fields
FOR EACH ROW EXECUTE FUNCTION metadata.reject_published_semantic_asset_change();

COMMENT ON COLUMN metadata.semantic_fields.classification IS
    'Metadata visibility classification; technical join keys follow the least-classified governed dimension that requires them';
