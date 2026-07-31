package com.huaweidb.queryproxy.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.config.security.SecretValue;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.execution.QueryEngineRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PhysicalSchemaInspectorTests {

    @Test
    void sanitizesAndBoundsUntrustedMetadataComments() {
        assertThat(PhysicalSchemaInspector.boundedNullable("line\u0000one\nline two", 13))
                .isEqualTo("line one line");
        assertThat(PhysicalSchemaInspector.boundedNullable("\u0000\n", 8)).isNull();
    }

    @Test
    void inspectsOnlyAllowlistedTablesWithStableFingerprints() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:schema-inspector;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("DROP ALL OBJECTS");
        jdbcTemplate.execute(
                """
                CREATE TABLE PUBLIC.ORDERS (
                    ID BIGINT PRIMARY KEY, AMOUNT DECIMAL(18,2) NOT NULL)
                """);
        jdbcTemplate.execute("CREATE TABLE PUBLIC.SECRETS (SECRET_VALUE VARCHAR(128))");
        jdbcTemplate.execute("CREATE INDEX IX_ORDERS_AMOUNT ON PUBLIC.ORDERS (AMOUNT)");
        QueryProxyProperties properties = mock(QueryProxyProperties.class);
        when(properties.dataSourceId()).thenReturn("test-mysql");
        when(properties.allowedTables()).thenReturn(List.of("PUBLIC.ORDERS"));
        PhysicalSchemaInspector inspector =
                new PhysicalSchemaInspector(
                        dataSource,
                        properties,
                        Clock.fixed(Instant.parse("2026-07-28T12:00:00Z"), ZoneOffset.UTC));

        var first = inspector.inspect("test-mysql");
        var second = inspector.inspect("test-mysql");

        assertThat(first.snapshotFingerprint()).isEqualTo(second.snapshotFingerprint()).hasSize(64);
        assertThat(first.tables())
                .singleElement()
                .satisfies(
                        table -> {
                            assertThat(table.name()).isEqualTo("ORDERS");
                            assertThat(table.columns())
                                    .extracting(column -> column.name())
                                    .containsExactly("ID", "AMOUNT");
                            assertThat(table.indexes())
                                    .extracting(index -> index.name())
                                    .contains("IX_ORDERS_AMOUNT");
                        });
        assertThat(first.toString()).doesNotContain("SECRETS");
    }

    @Test
    void routesSchemaInspectionByConfiguredDataSourceId() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:schema-engine-route;DB_CLOSE_DELAY=-1");
        new JdbcTemplate(dataSource).execute("CREATE TABLE PUBLIC.ORDERS (ID BIGINT PRIMARY KEY)");
        QueryProxyProperties.EngineSettings settings =
                new QueryProxyProperties.EngineSettings(
                        "trino-primary",
                        QueryProxyProperties.EngineType.TRINO,
                        "trino-catalog",
                        "jdbc:trino://trino.test.invalid:8443/analytics",
                        "query_readonly",
                        new SecretValue("test-only-QueryDb-7vN2mQ9x"),
                        List.of("retail"),
                        List.of("PUBLIC.ORDERS"),
                        List.of("COUNT"),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(10),
                        2,
                        100,
                        10_000,
                        100_000);
        QueryEngineRegistry registry = mock(QueryEngineRegistry.class);
        when(registry.requireDataSource("trino-catalog"))
                .thenReturn(
                        new QueryEngineRegistry.EngineHandle(settings, dataSource, false, null));
        PhysicalSchemaInspector inspector =
                new PhysicalSchemaInspector(
                        registry,
                        mock(QueryProxyProperties.class),
                        Clock.fixed(Instant.parse("2026-07-28T12:00:00Z"), ZoneOffset.UTC));

        var snapshot = inspector.inspect("trino-catalog");

        assertThat(snapshot.dataSourceId()).isEqualTo("trino-catalog");
        assertThat(snapshot.tables()).extracting("name").containsExactly("ORDERS");
        verify(registry).requireDataSource("trino-catalog");
    }
}
