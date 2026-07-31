package com.huaweidb.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.config.SchemaRetrievalProperties;
import com.huaweidb.schema.AuthorizedSchemaContext.DeniedAssetType;
import com.huaweidb.semantic.SemanticCatalogService;
import java.time.Duration;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DefaultAuthorizedSchemaRetrieverTests {

    private DefaultAuthorizedSchemaRetriever retriever;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:retriever;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP ALL OBJECTS");
        jdbcTemplate.execute("CREATE SCHEMA metadata");
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.schema_sync_runs (
                    data_source_id VARCHAR(128), semantic_model_version VARCHAR(64),
                    snapshot_fingerprint CHAR(64),
                    PRIMARY KEY (data_source_id, semantic_model_version))
                """);
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.physical_schema_assets (
                    semantic_model_version VARCHAR(64), asset_key VARCHAR(512),
                    asset_type VARCHAR(16),
                    dataset_id VARCHAR(128), field_id VARCHAR(128), display_text VARCHAR(2048),
                    embedding_vector VARCHAR(8192), embedding_version VARCHAR(64), active BOOLEAN)
                """);
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.semantic_terms (
                    semantic_model_version VARCHAR(64), term_id VARCHAR(128),
                    term VARCHAR(256), asset_type VARCHAR(16), asset_id VARCHAR(128))
                """);
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.semantic_metrics (
                    semantic_model_version VARCHAR(64), metric_id VARCHAR(128),
                    display_name VARCHAR(256), status VARCHAR(16))
                """);
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.semantic_dimensions (
                    semantic_model_version VARCHAR(64), dimension_id VARCHAR(128),
                    display_name VARCHAR(256), status VARCHAR(16))
                """);
        SchemaRetrievalProperties properties =
                new SchemaRetrievalProperties(
                        "test-mysql",
                        8,
                        64,
                        1200,
                        32,
                        "local-hash-v1",
                        Duration.ofMinutes(15),
                        false);
        SemanticCatalogService catalogService =
                (version, subject, requestContext) -> {
                    assertThat(version).isEqualTo("retail-v1");
                    assertThat(subject).isEqualTo(SchemaTestFixtures.admin());
                    assertThat(requestContext).isEqualTo(SchemaTestFixtures.requestContext());
                    return SchemaTestFixtures.authorizedCatalog();
                };
        retriever = new DefaultAuthorizedSchemaRetriever(catalogService, properties, jdbcTemplate);

        jdbcTemplate.update(
                "INSERT INTO metadata.schema_sync_runs VALUES (?, ?, ?)",
                "test-mysql",
                "retail-v1",
                "a".repeat(64));
        insertTerm("term:sales", "sales", "METRIC", "metric:sales");
        insertTerm("term:margin", "gross margin", "METRIC", "metric:gross_margin");
        jdbcTemplate.update(
                "INSERT INTO metadata.semantic_metrics VALUES (?, ?, ?, ?)",
                "retail-v1",
                "metric:sales",
                "Sales Amount",
                "ACTIVE");
        jdbcTemplate.update(
                "INSERT INTO metadata.semantic_metrics VALUES (?, ?, ?, ?)",
                "retail-v1",
                "metric:gross_margin",
                "Gross Margin",
                "ACTIVE");
        jdbcTemplate.update(
                "INSERT INTO metadata.semantic_dimensions VALUES (?, ?, ?, ?)",
                "retail-v1",
                "dimension:ordered_at",
                "Order Date",
                "ACTIVE");
        jdbcTemplate.update(
                "INSERT INTO metadata.semantic_dimensions VALUES (?, ?, ?, ?)",
                "retail-v1",
                "dimension:customer_tier",
                "Customer Tier",
                "ACTIVE");
        insert(
                "column:analytics.orders.amount",
                "COLUMN",
                "dataset:orders",
                "field:orders.amount",
                "column analytics.orders.amount field field:orders.amount type DECIMAL");
        insert(
                "column:finance.payroll.salary",
                "COLUMN",
                "dataset:payroll",
                "field:payroll.salary",
                "restricted payroll salary secret-marker");
    }

    @Test
    void filtersUnauthorizedAssetsBeforeRankingAndExplainsRecall() {
        var result =
                retriever.retrieve(
                        "sales amount",
                        "retail-v1",
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext());

        assertThat(result.policyVersion()).isEqualTo("policy-v1");
        assertThat(result.maximumRows()).isEqualTo(100);
        assertThat(result.deniedAssetTypes()).isEmpty();
        assertThat(result.retrievalVersion()).hasSize(64);
        assertThat(result.chunks()).isNotEmpty();
        assertThat(result.chunks())
                .allSatisfy(
                        chunk -> {
                            assertThat(chunk.domainId()).isEqualTo("retail");
                            assertThat(chunk.reasons()).isNotEmpty();
                        })
                .noneSatisfy(chunk -> assertThat(chunk.content()).contains("secret-marker"));
        assertThat(result.chunks())
                .anySatisfy(
                        chunk -> {
                            assertThat(chunk.assetKey()).isEqualTo("metric:sales");
                            assertThat(chunk.content())
                                    .contains(
                                            "domain retail",
                                            "default_time_dimension dimension:ordered_at");
                            assertThat(chunk.reasons()).contains("SEMANTIC_DEPENDENCY");
                        });
        assertThat(result.chunks())
                .anySatisfy(
                        chunk -> {
                            assertThat(chunk.assetKey()).isEqualTo("dimension:ordered_at");
                            assertThat(chunk.reasons()).contains("SEMANTIC_DEPENDENCY");
                        });
    }

    @Test
    void reportsOnlyTheTypeOfAnExactlyMatchedUnauthorizedAsset() {
        var metricResult =
                retriever.retrieve(
                        "gross margin by month",
                        "retail-v1",
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext());
        var dimensionResult =
                retriever.retrieve(
                        "sales amount by customer tier",
                        "retail-v1",
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext());

        assertThat(metricResult.deniedAssetTypes()).containsExactly(DeniedAssetType.METRIC);
        assertThat(dimensionResult.deniedAssetTypes()).containsExactly(DeniedAssetType.DIMENSION);
        assertThat(metricResult.toString())
                .doesNotContain("metric:gross_margin", "Gross Margin", "gross margin");
        assertThat(dimensionResult.toString())
                .doesNotContain("dimension:customer_tier", "Customer Tier", "customer tier");
    }

    private void insertTerm(String termId, String term, String type, String assetId) {
        jdbcTemplate.update(
                "INSERT INTO metadata.semantic_terms VALUES (?, ?, ?, ?, ?)",
                "retail-v1",
                termId,
                term,
                type,
                assetId);
    }

    private void insert(String key, String type, String dataset, String field, String text) {
        jdbcTemplate.update(
                "INSERT INTO metadata.physical_schema_assets VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE)",
                "retail-v1",
                key,
                type,
                dataset,
                field,
                text,
                HashEmbedding.encode(HashEmbedding.embed(text, 32)),
                "local-hash-v1");
    }
}
