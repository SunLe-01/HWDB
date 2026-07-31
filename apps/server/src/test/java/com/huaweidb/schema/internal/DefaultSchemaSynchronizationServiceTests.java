package com.huaweidb.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.huaweidb.config.SchemaRetrievalProperties;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.schema.SchemaAuthorizationException;
import com.huaweidb.schema.SchemaSnapshotGateway;
import com.huaweidb.schema.SchemaSynchronizationResult;
import com.huaweidb.semantic.SemanticCatalogService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DefaultSchemaSynchronizationServiceTests {

    private DefaultSchemaSynchronizationService service;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:synchronizer;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP ALL OBJECTS");
        jdbcTemplate.execute("CREATE SCHEMA metadata");
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.schema_sync_runs (
                    data_source_id VARCHAR(128), semantic_model_version VARCHAR(64),
                    snapshot_fingerprint CHAR(64), captured_at TIMESTAMP WITH TIME ZONE,
                    synchronized_at TIMESTAMP WITH TIME ZONE,
                    table_count INTEGER, column_count INTEGER,
                    PRIMARY KEY (data_source_id, semantic_model_version))
                """);
        jdbcTemplate.execute(
                """
                CREATE TABLE metadata.physical_schema_assets (
                    data_source_id VARCHAR(128), semantic_model_version VARCHAR(64),
                    asset_key VARCHAR(512), asset_type VARCHAR(16),
                    physical_schema VARCHAR(128), physical_table VARCHAR(128),
                    physical_column VARCHAR(128), dataset_id VARCHAR(128), field_id VARCHAR(128),
                    display_text VARCHAR(2048), source_comment VARCHAR(512),
                    index_summary VARCHAR(2048),
                    embedding_vector VARCHAR(8192), embedding_version VARCHAR(64),
                    asset_fingerprint CHAR(64), active BOOLEAN)
                """);
        SchemaSnapshotGateway gateway = mock(SchemaSnapshotGateway.class);
        when(gateway.inspect(SchemaTestFixtures.requestContext()))
                .thenReturn(
                        snapshot("a".repeat(64), true),
                        snapshot("a".repeat(64), true),
                        snapshot("b".repeat(64), false));
        SemanticCatalogService catalogService = mock(SemanticCatalogService.class);
        when(catalogService.loadAuthorizedCatalog(
                        "retail-v1",
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext()))
                .thenReturn(SchemaTestFixtures.authorizedCatalog());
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
        service =
                new DefaultSchemaSynchronizationService(
                        gateway,
                        catalogService,
                        properties,
                        jdbcTemplate,
                        Clock.fixed(Instant.parse("2026-07-28T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void detectsUnchangedFingerprintAndDeletesRemovedAssets() {
        SchemaSynchronizationResult first = synchronize();
        SchemaSynchronizationResult second = synchronize();
        SchemaSynchronizationResult third = synchronize();

        assertThat(first.status()).isEqualTo(SchemaSynchronizationResult.Status.UPDATED);
        assertThat(second.status()).isEqualTo(SchemaSynchronizationResult.Status.UNCHANGED);
        assertThat(third.status()).isEqualTo(SchemaSynchronizationResult.Status.UPDATED);
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM metadata.physical_schema_assets",
                                Integer.class))
                .isZero();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "SELECT snapshot_fingerprint FROM metadata.schema_sync_runs",
                                String.class))
                .isEqualTo("b".repeat(64));
    }

    @Test
    void persistsBoundedSourceMetadataWithoutAddingDisabledCommentsToPromptChunks() {
        synchronize();

        Map<String, Object> tableAsset =
                jdbcTemplate.queryForMap(
                        """
                SELECT display_text, source_comment, index_summary
                FROM metadata.physical_schema_assets
                WHERE asset_type = 'TABLE'
                """);
        assertThat(tableAsset.get("SOURCE_COMMENT")).isEqualTo("sensitive comment");
        assertThat(tableAsset.get("DISPLAY_TEXT").toString())
                .contains("indexes IX_ORDERS")
                .doesNotContain("sensitive comment");
        assertThat(tableAsset.get("INDEX_SUMMARY").toString()).hasSize(2048);
        assertThat(tableAsset.get("DISPLAY_TEXT").toString()).hasSizeLessThanOrEqualTo(1200);
    }

    @Test
    void rejectsSynchronizationWithoutDataAdministratorRoleAtTheDomainBoundary() {
        SubjectContext analyst =
                new SubjectContext(
                        ContractVersions.V1,
                        "analyst-1",
                        SubjectContext.SubjectType.USER,
                        "org-1",
                        List.of("ANALYST"),
                        List.of(),
                        1L);

        assertThatThrownBy(
                        () ->
                                service.synchronize(
                                        "retail-v1", analyst, SchemaTestFixtures.requestContext()))
                .isInstanceOf(SchemaAuthorizationException.class);
    }

    private SchemaSynchronizationResult synchronize() {
        return service.synchronize(
                "retail-v1", SchemaTestFixtures.admin(), SchemaTestFixtures.requestContext());
    }

    private static PhysicalSchemaSnapshot snapshot(String fingerprint, boolean includeOrders) {
        List<PhysicalSchemaSnapshot.SchemaTable> tables =
                includeOrders
                        ? List.of(
                                new PhysicalSchemaSnapshot.SchemaTable(
                                        "analytics",
                                        "orders",
                                        "TABLE",
                                        "sensitive\u0000comment",
                                        "c".repeat(64),
                                        List.of(
                                                column("amount", "d".repeat(64)),
                                                column("ordered_at", "e".repeat(64)),
                                                column("unmapped_secret", "f".repeat(64))),
                                        List.of(
                                                new PhysicalSchemaSnapshot.SchemaIndex(
                                                        "IX_ORDERS",
                                                        false,
                                                        List.of("x".repeat(2100)),
                                                        "1".repeat(64)))))
                        : List.of();
        return new PhysicalSchemaSnapshot(
                ContractVersions.V1, "test-mysql", fingerprint, Instant.EPOCH, tables);
    }

    private static PhysicalSchemaSnapshot.SchemaColumn column(String name, String fingerprint) {
        return new PhysicalSchemaSnapshot.SchemaColumn(
                name, 12, "VARCHAR", 1, true, 128, 0, null, fingerprint);
    }
}
