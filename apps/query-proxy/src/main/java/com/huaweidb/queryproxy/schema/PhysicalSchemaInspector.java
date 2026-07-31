package com.huaweidb.queryproxy.schema;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.execution.QueryEngineRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PhysicalSchemaInspector {

    private static final int MAXIMUM_COMMENT_LENGTH = 512;

    private final DataSource testDataSource;
    private final QueryProxyProperties properties;
    private final QueryEngineRegistry engineRegistry;
    private final Clock clock;

    @Autowired
    public PhysicalSchemaInspector(
            QueryEngineRegistry engineRegistry, QueryProxyProperties properties) {
        this(null, properties, engineRegistry, Clock.systemUTC());
    }

    PhysicalSchemaInspector(DataSource dataSource, QueryProxyProperties properties, Clock clock) {
        this(dataSource, properties, null, clock);
    }

    PhysicalSchemaInspector(
            QueryEngineRegistry engineRegistry, QueryProxyProperties properties, Clock clock) {
        this(null, properties, engineRegistry, clock);
    }

    private PhysicalSchemaInspector(
            DataSource testDataSource,
            QueryProxyProperties properties,
            QueryEngineRegistry engineRegistry,
            Clock clock) {
        this.testDataSource = testDataSource;
        this.properties = properties;
        this.engineRegistry = engineRegistry;
        this.clock = clock;
    }

    public PhysicalSchemaSnapshot inspect(String requestedDataSourceId) {
        InspectionTarget target = target(requestedDataSourceId);
        try (Connection connection = target.dataSource().getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            boolean mysql =
                    metadata.getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql");
            List<PhysicalSchemaSnapshot.SchemaTable> tables = new ArrayList<>();
            for (String allowedTable : target.allowedTables().stream().sorted().toList()) {
                QualifiedTable table = QualifiedTable.parse(allowedTable);
                inspectTable(metadata, table, mysql).ifPresent(tables::add);
            }
            tables.sort(
                    Comparator.comparing(PhysicalSchemaSnapshot.SchemaTable::schema)
                            .thenComparing(PhysicalSchemaSnapshot.SchemaTable::name));
            String snapshotFingerprint =
                    sha256(
                            tables.stream()
                                    .map(PhysicalSchemaSnapshot.SchemaTable::assetFingerprint)
                                    .reduce("", (left, right) -> left + "\n" + right));
            return new PhysicalSchemaSnapshot(
                    ContractVersions.V1,
                    requestedDataSourceId,
                    snapshotFingerprint,
                    Instant.now(clock),
                    tables);
        } catch (SQLException exception) {
            throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR, exception);
        }
    }

    private InspectionTarget target(String requestedDataSourceId) {
        if (engineRegistry != null) {
            QueryEngineRegistry.EngineHandle engine =
                    engineRegistry.requireDataSource(requestedDataSourceId);
            return new InspectionTarget(engine.dataSource(), engine.settings().allowedTables());
        }
        if (!properties.dataSourceId().equals(requestedDataSourceId)) {
            throw new QueryProxyException(ErrorCode.AUTHORIZATION_DENIED);
        }
        return new InspectionTarget(testDataSource, properties.allowedTables());
    }

    private static java.util.Optional<PhysicalSchemaSnapshot.SchemaTable> inspectTable(
            DatabaseMetaData metadata, QualifiedTable table, boolean mysql) throws SQLException {
        String catalog = mysql ? table.namespace() : null;
        String schema = mysql ? null : table.namespace();
        try (ResultSet rows =
                metadata.getTables(catalog, schema, table.name(), new String[] {"TABLE", "VIEW"})) {
            if (!rows.next()) {
                return java.util.Optional.empty();
            }
            String type = bounded(rows.getString("TABLE_TYPE"), 32);
            String comment = boundedNullable(rows.getString("REMARKS"), MAXIMUM_COMMENT_LENGTH);
            List<PhysicalSchemaSnapshot.SchemaColumn> columns = columns(metadata, table, mysql);
            List<PhysicalSchemaSnapshot.SchemaIndex> indexes = indexes(metadata, table, mysql);
            String canonical =
                    table.qualifiedName()
                            + "|"
                            + type
                            + "|"
                            + nullToEmpty(comment)
                            + "|"
                            + columns.stream()
                                    .map(PhysicalSchemaSnapshot.SchemaColumn::assetFingerprint)
                                    .toList()
                            + "|"
                            + indexes.stream()
                                    .map(PhysicalSchemaSnapshot.SchemaIndex::assetFingerprint)
                                    .toList();
            return java.util.Optional.of(
                    new PhysicalSchemaSnapshot.SchemaTable(
                            table.namespace(),
                            table.name(),
                            type,
                            comment,
                            sha256(canonical),
                            columns,
                            indexes));
        }
    }

    private static List<PhysicalSchemaSnapshot.SchemaColumn> columns(
            DatabaseMetaData metadata, QualifiedTable table, boolean mysql) throws SQLException {
        List<PhysicalSchemaSnapshot.SchemaColumn> result = new ArrayList<>();
        try (ResultSet rows =
                metadata.getColumns(
                        mysql ? table.namespace() : null,
                        mysql ? null : table.namespace(),
                        table.name(),
                        "%")) {
            while (rows.next()) {
                String name = bounded(rows.getString("COLUMN_NAME"), 128);
                int jdbcType = rows.getInt("DATA_TYPE");
                String typeName = bounded(rows.getString("TYPE_NAME"), 128);
                int ordinal = rows.getInt("ORDINAL_POSITION");
                boolean nullable = rows.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls;
                long size = Math.max(0, rows.getLong("COLUMN_SIZE"));
                int decimals = Math.max(0, rows.getInt("DECIMAL_DIGITS"));
                String comment = boundedNullable(rows.getString("REMARKS"), MAXIMUM_COMMENT_LENGTH);
                String canonical =
                        String.join(
                                "|",
                                table.qualifiedName(),
                                name,
                                Integer.toString(jdbcType),
                                typeName,
                                Integer.toString(ordinal),
                                Boolean.toString(nullable),
                                Long.toString(size),
                                Integer.toString(decimals),
                                nullToEmpty(comment));
                result.add(
                        new PhysicalSchemaSnapshot.SchemaColumn(
                                name,
                                jdbcType,
                                typeName,
                                ordinal,
                                nullable,
                                size,
                                decimals,
                                comment,
                                sha256(canonical)));
            }
        }
        result.sort(Comparator.comparingInt(PhysicalSchemaSnapshot.SchemaColumn::ordinalPosition));
        return List.copyOf(result);
    }

    private static List<PhysicalSchemaSnapshot.SchemaIndex> indexes(
            DatabaseMetaData metadata, QualifiedTable table, boolean mysql) throws SQLException {
        Map<String, MutableIndex> indexes = new LinkedHashMap<>();
        try (ResultSet rows =
                metadata.getIndexInfo(
                        mysql ? table.namespace() : null,
                        mysql ? null : table.namespace(),
                        table.name(),
                        false,
                        false)) {
            while (rows.next()) {
                String name = rows.getString("INDEX_NAME");
                String column = rows.getString("COLUMN_NAME");
                if (name != null && column != null) {
                    indexes.computeIfAbsent(
                                    bounded(name, 128),
                                    ignored -> new MutableIndex(!readBoolean(rows, "NON_UNIQUE")))
                            .columns()
                            .add(
                                    new IndexColumn(
                                            rows.getInt("ORDINAL_POSITION"), bounded(column, 128)));
                }
            }
        }
        return indexes.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(
                        entry -> {
                            List<String> columns =
                                    entry.getValue().columns().stream()
                                            .sorted(Comparator.comparingInt(IndexColumn::ordinal))
                                            .map(IndexColumn::name)
                                            .toList();
                            String canonical =
                                    table.qualifiedName()
                                            + "|"
                                            + entry.getKey()
                                            + "|"
                                            + entry.getValue().unique()
                                            + "|"
                                            + columns;
                            return new PhysicalSchemaSnapshot.SchemaIndex(
                                    entry.getKey(),
                                    entry.getValue().unique(),
                                    columns,
                                    sha256(canonical));
                        })
                .toList();
    }

    private static boolean readBoolean(ResultSet rows, String name) {
        try {
            return rows.getBoolean(name);
        } catch (SQLException exception) {
            throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR, exception);
        }
    }

    private static String bounded(String value, int maximum) {
        if (value == null || value.isBlank()) {
            throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR);
        }
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    static String boundedNullable(String value, int maximum) {
        if (value == null) {
            return null;
        }
        String sanitized =
                value.chars()
                        .map(character -> Character.isISOControl(character) ? ' ' : character)
                        .collect(
                                StringBuilder::new,
                                StringBuilder::appendCodePoint,
                                StringBuilder::append)
                        .toString()
                        .trim();
        if (sanitized.isBlank()) {
            return null;
        }
        return sanitized.length() <= maximum ? sanitized : sanitized.substring(0, maximum);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record QualifiedTable(String namespace, String name) {

        static QualifiedTable parse(String value) {
            int separator = value.indexOf('.');
            if (separator <= 0
                    || separator == value.length() - 1
                    || value.indexOf('.', separator + 1) >= 0) {
                throw new QueryProxyException(ErrorCode.INTERNAL_ERROR);
            }
            return new QualifiedTable(
                    value.substring(0, separator), value.substring(separator + 1));
        }

        String qualifiedName() {
            return namespace + "." + name;
        }
    }

    private record IndexColumn(int ordinal, String name) {}

    private record InspectionTarget(DataSource dataSource, List<String> allowedTables) {}

    private record MutableIndex(boolean unique, List<IndexColumn> columns) {
        MutableIndex(boolean unique) {
            this(unique, new ArrayList<>());
        }
    }
}
