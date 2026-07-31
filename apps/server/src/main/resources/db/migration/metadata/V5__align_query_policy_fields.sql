UPDATE metadata.policy_constraints
SET field_id = 'field:regions.region_code'
WHERE policy_set_id = 'policy-local-default'
  AND constraint_type = 'ROW_FILTER'
  AND field_id = 'store.region_code';

UPDATE metadata.policy_sets
SET policy_version = 'local-v3'
WHERE policy_set_id = 'policy-local-default'
  AND policy_version = 'local-v2';

COMMENT ON COLUMN metadata.policy_constraints.field_id IS
    'Semantic field ID resolved through the authorized catalog; never executable SQL';
