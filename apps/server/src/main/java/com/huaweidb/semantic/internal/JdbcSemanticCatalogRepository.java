package com.huaweidb.semantic.internal;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SemanticCatalog;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSemanticCatalogRepository implements SemanticCatalogRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcSemanticCatalogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<SemanticCatalog> findPublished(String semanticModelVersion) {
        List<VersionDatabaseRow> versions =
                jdbcTemplate.query(
                        """
                        SELECT v.semantic_model_version, v.semantic_version, v.status,
                               d.domain_id, d.display_name, d.classification, d.owner_id
                        FROM metadata.semantic_model_versions v
                        JOIN metadata.semantic_domains d ON d.domain_id = v.domain_id
                        WHERE v.semantic_model_version = ? AND v.status = 'PUBLISHED'
                              AND d.status = 'ACTIVE'
                        """,
                        DataClassRowMapper.newInstance(VersionDatabaseRow.class),
                        semanticModelVersion);
        if (versions.isEmpty()) {
            return Optional.empty();
        }
        VersionDatabaseRow version = versions.getFirst();
        Map<String, List<String>> metricDimensions = metricDimensions(semanticModelVersion);
        Map<String, List<String>> metricDatasets = metricDatasets(semanticModelVersion);
        Map<String, List<SemanticCatalog.FormulaNode>> formulaNodes =
                formulaNodes(semanticModelVersion);
        return Optional.of(
                new SemanticCatalog(
                        ContractVersions.V1,
                        version.semanticModelVersion(),
                        version.semanticVersion(),
                        SemanticCatalog.PublicationStatus.valueOf(version.status()),
                        List.of(
                                new SemanticCatalog.Domain(
                                        version.domainId(),
                                        version.displayName(),
                                        SemanticCatalog.Classification.valueOf(
                                                version.classification()),
                                        version.ownerId())),
                        datasets(semanticModelVersion),
                        fields(semanticModelVersion),
                        metrics(
                                semanticModelVersion,
                                metricDimensions,
                                metricDatasets,
                                formulaNodes),
                        dimensions(semanticModelVersion),
                        enumSets(semanticModelVersion),
                        terms(semanticModelVersion),
                        joins(semanticModelVersion)));
    }

    private List<SemanticCatalog.Field> fields(String version) {
        return jdbcTemplate
                .query(
                        """
                        SELECT field_id, dataset_id, physical_column, data_type,
                               nullable, classification
                        FROM metadata.semantic_fields
                        WHERE semantic_model_version = ?
                        ORDER BY field_id
                        """,
                        DataClassRowMapper.newInstance(FieldDatabaseRow.class),
                        version)
                .stream()
                .map(
                        row ->
                                new SemanticCatalog.Field(
                                        row.fieldId(),
                                        row.datasetId(),
                                        row.physicalColumn(),
                                        SemanticCatalog.DataType.valueOf(row.dataType()),
                                        row.nullable(),
                                        SemanticCatalog.Classification.valueOf(
                                                row.classification())))
                .toList();
    }

    private List<SemanticCatalog.Dataset> datasets(String version) {
        return jdbcTemplate
                .query(
                        """
                        SELECT dataset_id, domain_id, dataset_type, physical_catalog,
                               physical_schema, physical_object, quality_status,
                               refresh_status, classification
                        FROM metadata.semantic_datasets
                        WHERE semantic_model_version = ?
                        ORDER BY dataset_id
                        """,
                        DataClassRowMapper.newInstance(DatasetDatabaseRow.class),
                        version)
                .stream()
                .map(
                        row ->
                                new SemanticCatalog.Dataset(
                                        row.datasetId(),
                                        row.domainId(),
                                        SemanticCatalog.DatasetType.valueOf(row.datasetType()),
                                        row.physicalCatalog()
                                                + "."
                                                + row.physicalSchema()
                                                + "."
                                                + row.physicalObject(),
                                        SemanticCatalog.QualityStatus.valueOf(row.qualityStatus()),
                                        SemanticCatalog.RefreshStatus.valueOf(row.refreshStatus()),
                                        SemanticCatalog.Classification.valueOf(
                                                row.classification())))
                .toList();
    }

    private List<SemanticCatalog.Metric> metrics(
            String version,
            Map<String, List<String>> metricDimensions,
            Map<String, List<String>> metricDatasets,
            Map<String, List<SemanticCatalog.FormulaNode>> formulaNodes) {
        return jdbcTemplate
                .query(
                        """
                        SELECT metric_id, domain_id, dataset_id, display_name, data_type,
                               aggregation, unit, default_time_dimension_id,
                               root_formula_node_id, classification
                        FROM metadata.semantic_metrics
                        WHERE semantic_model_version = ? AND status = 'ACTIVE'
                        ORDER BY metric_id
                        """,
                        DataClassRowMapper.newInstance(MetricDatabaseRow.class),
                        version)
                .stream()
                .map(
                        row ->
                                new SemanticCatalog.Metric(
                                        row.metricId(),
                                        row.domainId(),
                                        row.datasetId(),
                                        row.displayName(),
                                        SemanticCatalog.DataType.valueOf(row.dataType()),
                                        SemanticCatalog.MetricAggregation.valueOf(
                                                row.aggregation()),
                                        row.unit(),
                                        row.defaultTimeDimensionId(),
                                        metricDimensions.getOrDefault(row.metricId(), List.of()),
                                        metricDatasets.getOrDefault(
                                                row.metricId(), List.of(row.datasetId())),
                                        row.rootFormulaNodeId(),
                                        formulaNodes.getOrDefault(row.metricId(), List.of()),
                                        SemanticCatalog.Classification.valueOf(
                                                row.classification())))
                .toList();
    }

    private Map<String, List<SemanticCatalog.FormulaNode>> formulaNodes(String version) {
        List<MetricFormulaDatabaseRow> rows =
                jdbcTemplate.query(
                        """
                        SELECT metric_id, node_id, node_type, field_id,
                               referenced_metric_id, constant_value, aggregate_function,
                               left_node_id, right_node_id
                        FROM metadata.semantic_metric_formula_nodes
                        WHERE semantic_model_version = ?
                        ORDER BY metric_id, node_id
                        """,
                        DataClassRowMapper.newInstance(MetricFormulaDatabaseRow.class),
                        version);
        Map<String, List<SemanticCatalog.FormulaNode>> grouped = new LinkedHashMap<>();
        rows.forEach(
                row ->
                        grouped.computeIfAbsent(row.metricId(), ignored -> new ArrayList<>())
                                .add(
                                        new SemanticCatalog.FormulaNode(
                                                row.nodeId(),
                                                SemanticCatalog.FormulaNodeType.valueOf(
                                                        row.nodeType()),
                                                row.fieldId(),
                                                row.referencedMetricId(),
                                                row.constantValue(),
                                                row.aggregateFunction() == null
                                                        ? null
                                                        : SemanticCatalog.AggregateFunction.valueOf(
                                                                row.aggregateFunction()),
                                                row.leftNodeId(),
                                                row.rightNodeId())));
        return grouped.entrySet().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    private Map<String, List<String>> metricDatasets(String version) {
        Map<String, List<String>> datasets = new LinkedHashMap<>();
        List<MetricAssetDatabaseRow> rows =
                jdbcTemplate.query(
                        """
                        SELECT metric_id, dataset_id
                        FROM metadata.semantic_metric_datasets
                        WHERE semantic_model_version = ?
                        ORDER BY metric_id, dataset_id
                        """,
                        DataClassRowMapper.newInstance(MetricAssetDatabaseRow.class),
                        version);
        rows.forEach(
                row ->
                        datasets.computeIfAbsent(row.metricId(), ignored -> new ArrayList<>())
                                .add(row.datasetId()));
        return datasets.entrySet().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    private Map<String, List<String>> metricDimensions(String version) {
        Map<String, List<String>> dimensions = new LinkedHashMap<>();
        List<MetricDimensionDatabaseRow> rows =
                jdbcTemplate.query(
                        """
                        SELECT metric_id, dimension_id
                        FROM metadata.semantic_metric_dimensions
                        WHERE semantic_model_version = ?
                        ORDER BY metric_id, dimension_id
                        """,
                        DataClassRowMapper.newInstance(MetricDimensionDatabaseRow.class),
                        version);
        rows.forEach(
                row ->
                        dimensions
                                .computeIfAbsent(row.metricId(), ignored -> new ArrayList<>())
                                .add(row.dimensionId()));
        return dimensions.entrySet().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
    }

    private List<SemanticCatalog.Dimension> dimensions(String version) {
        return jdbcTemplate
                .query(
                        """
                        SELECT dimension_id, domain_id, dataset_id, field_id, display_name,
                               data_type, enum_set_id, time_dimension, classification
                        FROM metadata.semantic_dimensions
                        WHERE semantic_model_version = ? AND status = 'ACTIVE'
                        ORDER BY dimension_id
                        """,
                        DataClassRowMapper.newInstance(DimensionDatabaseRow.class),
                        version)
                .stream()
                .map(
                        row ->
                                new SemanticCatalog.Dimension(
                                        row.dimensionId(),
                                        row.domainId(),
                                        row.datasetId(),
                                        row.fieldId(),
                                        row.displayName(),
                                        SemanticCatalog.DataType.valueOf(row.dataType()),
                                        row.enumSetId(),
                                        row.timeDimension(),
                                        SemanticCatalog.Classification.valueOf(
                                                row.classification())))
                .toList();
    }

    private List<SemanticCatalog.EnumSetDefinition> enumSets(String version) {
        List<EnumDatabaseRow> rows =
                jdbcTemplate.query(
                        """
                        SELECT s.enum_set_id, v.enum_value, v.display_name
                        FROM metadata.semantic_enum_sets s
                        JOIN metadata.semantic_enum_values v
                          ON v.semantic_model_version = s.semantic_model_version
                         AND v.enum_set_id = s.enum_set_id
                        WHERE s.semantic_model_version = ?
                        ORDER BY s.enum_set_id, v.sort_order, v.enum_value
                        """,
                        DataClassRowMapper.newInstance(EnumDatabaseRow.class),
                        version);
        Map<String, List<SemanticCatalog.EnumValue>> grouped = new LinkedHashMap<>();
        rows.forEach(
                row ->
                        grouped.computeIfAbsent(row.enumSetId(), ignored -> new ArrayList<>())
                                .add(
                                        new SemanticCatalog.EnumValue(
                                                row.enumValue(), row.displayName())));
        return grouped.entrySet().stream()
                .map(
                        entry ->
                                new SemanticCatalog.EnumSetDefinition(
                                        entry.getKey(), entry.getValue()))
                .toList();
    }

    private List<SemanticCatalog.Term> terms(String version) {
        return jdbcTemplate
                .query(
                        """
                        SELECT term_id, term, asset_id
                        FROM metadata.semantic_terms
                        WHERE semantic_model_version = ?
                        ORDER BY term_id
                        """,
                        DataClassRowMapper.newInstance(TermDatabaseRow.class),
                        version)
                .stream()
                .map(row -> new SemanticCatalog.Term(row.termId(), row.term(), row.assetId()))
                .toList();
    }

    private List<SemanticCatalog.Join> joins(String version) {
        return jdbcTemplate
                .query(
                        """
                        SELECT join_id, left_dataset_id, left_field_id,
                               right_dataset_id, right_field_id, cardinality
                        FROM metadata.semantic_joins
                        WHERE semantic_model_version = ? AND enabled = TRUE
                        ORDER BY join_id
                        """,
                        DataClassRowMapper.newInstance(JoinDatabaseRow.class),
                        version)
                .stream()
                .map(
                        row ->
                                new SemanticCatalog.Join(
                                        row.joinId(),
                                        row.leftDatasetId(),
                                        row.leftFieldId(),
                                        row.rightDatasetId(),
                                        row.rightFieldId(),
                                        SemanticCatalog.JoinCardinality.valueOf(row.cardinality())))
                .toList();
    }

    private record VersionDatabaseRow(
            String semanticModelVersion,
            String semanticVersion,
            String status,
            String domainId,
            String displayName,
            String classification,
            String ownerId) {}

    private record DatasetDatabaseRow(
            String datasetId,
            String domainId,
            String datasetType,
            String physicalCatalog,
            String physicalSchema,
            String physicalObject,
            String qualityStatus,
            String refreshStatus,
            String classification) {}

    private record FieldDatabaseRow(
            String fieldId,
            String datasetId,
            String physicalColumn,
            String dataType,
            boolean nullable,
            String classification) {}

    private record MetricDatabaseRow(
            String metricId,
            String domainId,
            String datasetId,
            String displayName,
            String dataType,
            String aggregation,
            String unit,
            String defaultTimeDimensionId,
            String rootFormulaNodeId,
            String classification) {}

    private record MetricFormulaDatabaseRow(
            String metricId,
            String nodeId,
            String nodeType,
            String fieldId,
            String referencedMetricId,
            BigDecimal constantValue,
            String aggregateFunction,
            String leftNodeId,
            String rightNodeId) {}

    private record MetricAssetDatabaseRow(String metricId, String datasetId) {}

    private record MetricDimensionDatabaseRow(String metricId, String dimensionId) {}

    private record DimensionDatabaseRow(
            String dimensionId,
            String domainId,
            String datasetId,
            String fieldId,
            String displayName,
            String dataType,
            String enumSetId,
            boolean timeDimension,
            String classification) {}

    private record EnumDatabaseRow(String enumSetId, String enumValue, String displayName) {}

    private record TermDatabaseRow(String termId, String term, String assetId) {}

    private record JoinDatabaseRow(
            String joinId,
            String leftDatasetId,
            String leftFieldId,
            String rightDatasetId,
            String rightFieldId,
            String cardinality) {}
}
