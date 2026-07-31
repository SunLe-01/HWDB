package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class MigrationResourceTests {

    @Test
    void providesSeparateMetadataAndAuditBaselines() throws IOException {
        String metadata = read("db/migration/metadata/V1__create_metadata_baseline.sql");
        String audit = read("db/migration/audit/V1__create_audit_baseline.sql");

        assertThat(metadata).contains("CREATE SCHEMA IF NOT EXISTS metadata");
        assertThat(audit).contains("CREATE SCHEMA IF NOT EXISTS audit");
        assertThat(metadata).doesNotContain("dbgpt_retail_analytics");
        assertThat(audit).doesNotContain("dbgpt_retail_analytics");
    }

    @Test
    void identityMigrationContainsNoPasswordOrFixedHash() throws IOException {
        String migration = read("db/migration/metadata/V2__create_local_identity.sql");

        assertThat(migration)
                .contains("password_hash", "refresh_tokens", "token_hash")
                .contains("'usr-east-analyst'", "NULL, 'ACTIVE'")
                .doesNotContain("$2a$", "$2b$", "123456", "test-East-Analyst");
    }

    @Test
    void policyMigrationUsesRestrictedColumnsInsteadOfExecutableExpressions() throws IOException {
        String migration = read("db/migration/metadata/V3__create_authorization_policy.sql");

        assertThat(migration)
                .contains("role_grants", "attribute_rules", "policy_constraints")
                .contains("condition_operator", "constraint_type", "filter_operator")
                .doesNotContain("spel", "mvel", "script_body", "sql_expression");
    }

    @Test
    void auditMigrationIsSeparateAndAppendOriented() throws IOException {
        String migration = read("db/migration/audit/V2__create_audit_events.sql");

        assertThat(migration)
                .contains("audit.audit_events", "audit.audit_event_attributes")
                .doesNotContain("password", "access_token", "refresh_token", "raw_sql");
    }

    @Test
    void semanticMigrationUsesVersionedAstAndJoinGraph() throws IOException {
        String migration = read("db/migration/metadata/V4__create_semantic_catalog.sql");

        assertThat(migration)
                .contains(
                        "semantic_model_versions",
                        "semantic_metric_formula_nodes",
                        "semantic_joins",
                        "join:orders-items",
                        "ONE_TO_MANY",
                        "Published semantic assets are immutable",
                        "metric:gross_margin",
                        "dimension:order_date",
                        "local-v2")
                .doesNotContain("sql_expression", "script_body", "SELECT * FROM");
    }

    @Test
    void queryPolicyMigrationAlignsRowFiltersToSemanticFieldIds() throws IOException {
        String migration = read("db/migration/metadata/V5__align_query_policy_fields.sql");

        assertThat(migration)
                .contains(
                        "field:regions.region_code",
                        "constraint_type = 'ROW_FILTER'",
                        "policy_version = 'local-v3'")
                .doesNotContain("sql_expression", "script_body");
    }

    @Test
    void schemaRetrievalMigrationStoresOnlyGovernedMappingsAndFingerprints() throws IOException {
        String migration = read("db/migration/metadata/V6__create_authorized_schema_retrieval.sql");

        assertThat(migration)
                .contains(
                        "schema_sync_runs",
                        "physical_schema_assets",
                        "snapshot_fingerprint",
                        "asset_fingerprint",
                        "embedding_version",
                        "semantic_model_version",
                        "dataset_id",
                        "field_id")
                .doesNotContain("api_key", "password", "raw_prompt", "raw_response");
    }

    @Test
    void joinKeyMigrationMakesPolicyRequiredTechnicalKeysAvailable() throws IOException {
        String migration = read("db/migration/metadata/V7__align_join_key_classification.sql");

        assertThat(migration)
                .contains(
                        "field:sales_orders.customer_id",
                        "field:customers.customer_id",
                        "field:customers.region_id",
                        "field:regions.region_id",
                        "classification = 'INTERNAL'",
                        "DROP TRIGGER trg_semantic_fields_immutable",
                        "CREATE TRIGGER trg_semantic_fields_immutable",
                        "reject_published_semantic_asset_change")
                .doesNotContain("SELECT", "password", "secret");
    }

    @Test
    void productCategoryJoinKeyMigrationKeepsAuthorizedDimensionsExecutable() throws IOException {
        String migration =
                read(
                        "db/migration/metadata/"
                                + "V8__align_product_category_join_key_classification.sql");

        assertThat(migration)
                .contains(
                        "field:sales_order_items.product_id",
                        "field:products.product_id",
                        "field:products.category_id",
                        "classification = 'INTERNAL'",
                        "DROP TRIGGER trg_semantic_fields_immutable",
                        "CREATE TRIGGER trg_semantic_fields_immutable",
                        "reject_published_semantic_asset_change")
                .doesNotContain(
                        "field:products.product_name",
                        "field:products.unit_cost",
                        "SELECT",
                        "password",
                        "secret");
    }

    @Test
    void isolatesPostgresqlTriggerMigrationFromH2ApplicationTests() throws IOException {
        String testConfiguration = read("application-test.yml");
        String productionConfiguration = read("application.yml");

        assertThat(testConfiguration).contains("target: \"3\"");
        assertThat(productionConfiguration).doesNotContain("    target:");
    }

    private static String read(String path) throws IOException {
        try (var input = new ClassPathResource(path).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
