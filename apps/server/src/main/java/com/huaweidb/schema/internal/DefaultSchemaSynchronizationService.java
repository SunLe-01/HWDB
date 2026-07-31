package com.huaweidb.schema.internal;

import com.huaweidb.config.SchemaRetrievalProperties;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.schema.SchemaAuthorizationException;
import com.huaweidb.schema.SchemaSnapshotGateway;
import com.huaweidb.schema.SchemaSynchronizationResult;
import com.huaweidb.schema.SchemaSynchronizationService;
import com.huaweidb.semantic.SemanticCatalogService;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultSchemaSynchronizationService implements SchemaSynchronizationService {

    private static final int MAXIMUM_SOURCE_COMMENT_CHARACTERS = 512;
    private static final int MAXIMUM_INDEX_SUMMARY_CHARACTERS = 2048;

    private final SchemaSnapshotGateway snapshotGateway;
    private final SemanticCatalogService catalogService;
    private final SchemaRetrievalProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Autowired
    DefaultSchemaSynchronizationService(
            SchemaSnapshotGateway snapshotGateway,
            SemanticCatalogService catalogService,
            SchemaRetrievalProperties properties,
            JdbcTemplate jdbcTemplate) {
        this(snapshotGateway, catalogService, properties, jdbcTemplate, Clock.systemUTC());
    }

    DefaultSchemaSynchronizationService(
            SchemaSnapshotGateway snapshotGateway,
            SemanticCatalogService catalogService,
            SchemaRetrievalProperties properties,
            JdbcTemplate jdbcTemplate,
            Clock clock) {
        this.snapshotGateway = snapshotGateway;
        this.catalogService = catalogService;
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Override
    @Transactional
    public SchemaSynchronizationResult synchronize(
            String semanticModelVersion, SubjectContext subject, RequestContext requestContext) {
        if (!subject.roles().contains("DATA_ADMIN")) {
            throw new SchemaAuthorizationException();
        }
        SemanticCatalog catalog =
                catalogService
                        .loadAuthorizedCatalog(semanticModelVersion, subject, requestContext)
                        .catalog();
        PhysicalSchemaSnapshot snapshot = snapshotGateway.inspect(requestContext);
        Instant synchronizedAt = Instant.now(clock);
        List<String> currentFingerprints =
                jdbcTemplate.queryForList(
                        """
                SELECT snapshot_fingerprint FROM metadata.schema_sync_runs
                WHERE data_source_id = ? AND semantic_model_version = ?
                """,
                        String.class,
                        snapshot.dataSourceId(),
                        semanticModelVersion);
        String currentFingerprint =
                currentFingerprints.isEmpty() ? null : currentFingerprints.getFirst();
        if (snapshot.snapshotFingerprint().equals(currentFingerprint)) {
            return result(
                    snapshot,
                    semanticModelVersion,
                    SchemaSynchronizationResult.Status.UNCHANGED,
                    synchronizedAt);
        }

        Map<String, SemanticCatalog.Dataset> datasets = datasetsByPhysicalName(catalog);
        Map<String, Map<String, SemanticCatalog.Field>> fields = fieldsByDataset(catalog);
        List<SchemaAsset> assets = new ArrayList<>();
        for (PhysicalSchemaSnapshot.SchemaTable table : snapshot.tables()) {
            SemanticCatalog.Dataset dataset =
                    datasets.get("mysql." + table.schema() + "." + table.name());
            if (dataset == null) {
                continue;
            }
            String indexSummary =
                    boundedNullable(
                            table.indexes().stream()
                                    .map(
                                            index ->
                                                    index.name()
                                                            + "("
                                                            + String.join(",", index.columns())
                                                            + ")")
                                    .collect(java.util.stream.Collectors.joining(";")),
                            MAXIMUM_INDEX_SUMMARY_CHARACTERS);
            String sourceComment =
                    boundedNullable(table.comment(), MAXIMUM_SOURCE_COMMENT_CHARACTERS);
            String tableText =
                    promptText(
                            "table "
                                    + table.schema()
                                    + "."
                                    + table.name()
                                    + " dataset "
                                    + dataset.datasetId(),
                            sourceComment,
                            indexSummary);
            assets.add(
                    asset(
                            snapshot.dataSourceId(),
                            semanticModelVersion,
                            "table:" + table.schema() + "." + table.name(),
                            "TABLE",
                            table.schema(),
                            table.name(),
                            null,
                            dataset.datasetId(),
                            null,
                            tableText,
                            sourceComment,
                            indexSummary,
                            table.assetFingerprint()));
            Map<String, SemanticCatalog.Field> tableFields =
                    fields.getOrDefault(dataset.datasetId(), Map.of());
            for (PhysicalSchemaSnapshot.SchemaColumn column : table.columns()) {
                SemanticCatalog.Field field = tableFields.get(column.name());
                if (field == null) {
                    continue;
                }
                String sourceColumnComment =
                        boundedNullable(column.comment(), MAXIMUM_SOURCE_COMMENT_CHARACTERS);
                String text =
                        promptText(
                                "column "
                                        + table.schema()
                                        + "."
                                        + table.name()
                                        + "."
                                        + column.name()
                                        + " field "
                                        + field.fieldId()
                                        + " type "
                                        + column.typeName()
                                        + " nullable "
                                        + column.nullable(),
                                sourceColumnComment,
                                null);
                assets.add(
                        asset(
                                snapshot.dataSourceId(),
                                semanticModelVersion,
                                "column:"
                                        + table.schema()
                                        + "."
                                        + table.name()
                                        + "."
                                        + column.name(),
                                "COLUMN",
                                table.schema(),
                                table.name(),
                                column.name(),
                                dataset.datasetId(),
                                field.fieldId(),
                                text,
                                sourceColumnComment,
                                null,
                                column.assetFingerprint()));
            }
        }

        Map<String, String> currentAssets = new HashMap<>();
        jdbcTemplate
                .queryForList(
                        """
                        SELECT asset_key AS "assetKey", asset_fingerprint AS "assetFingerprint"
                        FROM metadata.physical_schema_assets
                        WHERE data_source_id = ? AND semantic_model_version = ?
                        """,
                        snapshot.dataSourceId(),
                        semanticModelVersion)
                .forEach(
                        row ->
                                currentAssets.put(
                                        row.get("assetKey").toString(),
                                        row.get("assetFingerprint").toString()));
        Set<String> desiredKeys =
                assets.stream()
                        .map(SchemaAsset::assetKey)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
        currentAssets.keySet().stream()
                .filter(assetKey -> !desiredKeys.contains(assetKey))
                .forEach(
                        assetKey ->
                                delete(snapshot.dataSourceId(), semanticModelVersion, assetKey));
        assets.stream()
                .filter(asset -> !asset.fingerprint().equals(currentAssets.get(asset.assetKey())))
                .forEach(
                        asset -> {
                            delete(
                                    asset.dataSourceId(),
                                    asset.semanticModelVersion(),
                                    asset.assetKey());
                            insert(asset);
                        });
        jdbcTemplate.update(
                """
                DELETE FROM metadata.schema_sync_runs
                WHERE data_source_id = ? AND semantic_model_version = ?
                """,
                snapshot.dataSourceId(),
                semanticModelVersion);
        jdbcTemplate.update(
                """
                INSERT INTO metadata.schema_sync_runs
                    (data_source_id, semantic_model_version, snapshot_fingerprint, captured_at,
                     synchronized_at, table_count, column_count)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                snapshot.dataSourceId(),
                semanticModelVersion,
                snapshot.snapshotFingerprint(),
                OffsetDateTime.ofInstant(snapshot.capturedAt(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(synchronizedAt, ZoneOffset.UTC),
                (int) assets.stream().filter(asset -> "TABLE".equals(asset.assetType())).count(),
                (int) assets.stream().filter(asset -> "COLUMN".equals(asset.assetType())).count());
        return result(
                snapshot,
                semanticModelVersion,
                SchemaSynchronizationResult.Status.UPDATED,
                synchronizedAt);
    }

    private SchemaAsset asset(
            String dataSourceId,
            String version,
            String key,
            String type,
            String schema,
            String table,
            String column,
            String datasetId,
            String fieldId,
            String text,
            String comment,
            String indexSummary,
            String fingerprint) {
        return new SchemaAsset(
                dataSourceId,
                version,
                key,
                type,
                schema,
                table,
                column,
                datasetId,
                fieldId,
                text,
                comment,
                indexSummary,
                HashEmbedding.encode(HashEmbedding.embed(text, properties.embeddingDimensions())),
                properties.embeddingVersion(),
                fingerprint);
    }

    private void insert(SchemaAsset asset) {
        jdbcTemplate.update(
                """
                INSERT INTO metadata.physical_schema_assets
                    (data_source_id, semantic_model_version, asset_key, asset_type,
                     physical_schema, physical_table, physical_column, dataset_id, field_id,
                     display_text, source_comment,
                     index_summary, embedding_vector, embedding_version, asset_fingerprint, active)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                """,
                asset.dataSourceId(),
                asset.semanticModelVersion(),
                asset.assetKey(),
                asset.assetType(),
                asset.schema(),
                asset.table(),
                asset.column(),
                asset.datasetId(),
                asset.fieldId(),
                asset.text(),
                asset.comment(),
                asset.indexSummary(),
                asset.embedding(),
                asset.embeddingVersion(),
                asset.fingerprint());
    }

    private void delete(String dataSourceId, String semanticModelVersion, String assetKey) {
        jdbcTemplate.update(
                """
                DELETE FROM metadata.physical_schema_assets
                WHERE data_source_id = ? AND semantic_model_version = ? AND asset_key = ?
                """,
                dataSourceId,
                semanticModelVersion,
                assetKey);
    }

    private SchemaSynchronizationResult result(
            PhysicalSchemaSnapshot snapshot,
            String version,
            SchemaSynchronizationResult.Status status,
            Instant now) {
        return new SchemaSynchronizationResult(
                snapshot.dataSourceId(),
                snapshot.snapshotFingerprint(),
                version,
                status,
                snapshot.tables().size(),
                snapshot.tables().stream().mapToInt(table -> table.columns().size()).sum(),
                now);
    }

    private String bounded(String value) {
        return value.length() <= properties.maximumChunkCharacters()
                ? value
                : value.substring(0, properties.maximumChunkCharacters());
    }

    private String promptText(String base, String sourceComment, String indexSummary) {
        StringBuilder value = new StringBuilder(base);
        if (indexSummary != null) {
            value.append(" indexes ").append(indexSummary);
        }
        if (properties.includeComments() && sourceComment != null) {
            value.append(" comment ").append(sourceComment);
        }
        return bounded(value.toString());
    }

    private static String boundedNullable(String value, int maximumCharacters) {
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
        return sanitized.length() <= maximumCharacters
                ? sanitized
                : sanitized.substring(0, maximumCharacters);
    }

    private static Map<String, SemanticCatalog.Dataset> datasetsByPhysicalName(
            SemanticCatalog catalog) {
        return catalog.datasets().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                SemanticCatalog.Dataset::physicalObject, dataset -> dataset));
    }

    private static Map<String, Map<String, SemanticCatalog.Field>> fieldsByDataset(
            SemanticCatalog catalog) {
        Map<String, Map<String, SemanticCatalog.Field>> result = new HashMap<>();
        for (SemanticCatalog.Field field : catalog.fields()) {
            result.computeIfAbsent(field.datasetId(), ignored -> new HashMap<>())
                    .put(field.physicalColumn(), field);
        }
        return result;
    }

    private record SchemaAsset(
            String dataSourceId,
            String semanticModelVersion,
            String assetKey,
            String assetType,
            String schema,
            String table,
            String column,
            String datasetId,
            String fieldId,
            String text,
            String comment,
            String indexSummary,
            String embedding,
            String embeddingVersion,
            String fingerprint) {}
}
