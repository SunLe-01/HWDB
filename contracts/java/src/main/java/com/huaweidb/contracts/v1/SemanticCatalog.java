package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

public record SemanticCatalog(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @JsonProperty("semantic_version") @NotBlank @Size(max = 32) String semanticVersion,
        @NotNull PublicationStatus status,
        @NotNull @Valid @Size(max = 32) List<Domain> domains,
        @NotNull @Valid @Size(max = 128) List<Dataset> datasets,
        @Valid @Size(max = 2048) List<Field> fields,
        @NotNull @Valid @Size(max = 512) List<Metric> metrics,
        @NotNull @Valid @Size(max = 512) List<Dimension> dimensions,
        @JsonProperty("enum_sets") @NotNull @Valid @Size(max = 128)
                List<EnumSetDefinition> enumSets,
        @NotNull @Valid @Size(max = 512) List<Term> terms,
        @NotNull @Valid @Size(max = 512) List<Join> joins) {

    public SemanticCatalog {
        domains = List.copyOf(Objects.requireNonNull(domains, "domains"));
        datasets = List.copyOf(Objects.requireNonNull(datasets, "datasets"));
        fields = fields == null ? List.of() : List.copyOf(fields);
        metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
        dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions"));
        enumSets = List.copyOf(Objects.requireNonNull(enumSets, "enumSets"));
        terms = List.copyOf(Objects.requireNonNull(terms, "terms"));
        joins = List.copyOf(Objects.requireNonNull(joins, "joins"));
    }

    public SemanticCatalog(
            String contractVersion,
            String semanticModelVersion,
            String semanticVersion,
            PublicationStatus status,
            List<Domain> domains,
            List<Dataset> datasets,
            List<Metric> metrics,
            List<Dimension> dimensions,
            List<EnumSetDefinition> enumSets,
            List<Term> terms,
            List<Join> joins) {
        this(
                contractVersion,
                semanticModelVersion,
                semanticVersion,
                status,
                domains,
                datasets,
                List.of(),
                metrics,
                dimensions,
                enumSets,
                terms,
                joins);
    }

    public enum PublicationStatus {
        DRAFT,
        PUBLISHED,
        RETIRED
    }

    public enum Classification {
        PUBLIC,
        INTERNAL,
        CONFIDENTIAL,
        RESTRICTED
    }

    public enum QualityStatus {
        VERIFIED,
        WARNING,
        FAILED
    }

    public enum RefreshStatus {
        CURRENT,
        STALE,
        FAILED
    }

    public enum DatasetType {
        FACT,
        DIMENSION,
        BRIDGE
    }

    public enum DataType {
        STRING,
        INTEGER,
        DECIMAL,
        DATE,
        TIMESTAMP,
        BOOLEAN
    }

    public enum MetricAggregation {
        SUM,
        COUNT,
        COUNT_DISTINCT,
        AVERAGE,
        DERIVED
    }

    public enum FormulaNodeType {
        FIELD,
        METRIC,
        CONSTANT,
        AGGREGATE,
        ADD,
        SUBTRACT,
        MULTIPLY,
        DIVIDE
    }

    public enum AggregateFunction {
        SUM,
        COUNT,
        COUNT_DISTINCT,
        AVERAGE
    }

    public enum JoinCardinality {
        ONE_TO_ONE,
        ONE_TO_ZERO_OR_ONE,
        ONE_TO_MANY,
        MANY_TO_ONE,
        MANY_TO_MANY
    }

    public record Domain(
            @JsonProperty("domain_id") @NotBlank @Size(max = 128) String domainId,
            @JsonProperty("display_name") @NotBlank @Size(max = 128) String displayName,
            @NotNull Classification classification,
            @JsonProperty("owner_id") @NotBlank @Size(max = 128) String ownerId) {}

    public record Dataset(
            @JsonProperty("dataset_id") @NotBlank @Size(max = 128) String datasetId,
            @JsonProperty("domain_id") @NotBlank @Size(max = 128) String domainId,
            @NotNull DatasetType type,
            @JsonProperty("physical_object") @NotBlank @Size(max = 256) String physicalObject,
            @NotNull QualityStatus quality,
            @JsonProperty("refresh_status") @NotNull RefreshStatus refreshStatus,
            @NotNull Classification classification) {}

    public record Field(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @JsonProperty("dataset_id") @NotBlank @Size(max = 128) String datasetId,
            @JsonProperty("physical_column") @NotBlank @Size(max = 128) String physicalColumn,
            @JsonProperty("data_type") @NotNull DataType dataType,
            boolean nullable,
            @NotNull Classification classification) {}

    public record Metric(
            @JsonProperty("metric_id") @NotBlank @Size(max = 128) String metricId,
            @JsonProperty("domain_id") @NotBlank @Size(max = 128) String domainId,
            @JsonProperty("dataset_id") @NotBlank @Size(max = 128) String datasetId,
            @JsonProperty("display_name") @NotBlank @Size(max = 128) String displayName,
            @NotNull DataType dataType,
            @NotNull MetricAggregation aggregation,
            @NotBlank @Size(max = 32) String unit,
            @JsonProperty("default_time_dimension_id") @Size(max = 128)
                    String defaultTimeDimensionId,
            @JsonProperty("available_dimension_ids") @NotNull @Size(max = 128)
                    List<@NotBlank @Size(max = 128) String> availableDimensionIds,
            @JsonProperty("required_dataset_ids") @NotNull @Size(min = 1, max = 32)
                    List<@NotBlank @Size(max = 128) String> requiredDatasetIds,
            @JsonProperty("root_formula_node_id") @NotBlank @Size(max = 128)
                    String rootFormulaNodeId,
            @JsonProperty("formula_nodes") @NotNull @Valid @Size(min = 1, max = 128)
                    List<FormulaNode> formulaNodes,
            @NotNull Classification classification) {

        public Metric {
            availableDimensionIds =
                    List.copyOf(
                            Objects.requireNonNull(availableDimensionIds, "availableDimensionIds"));
            requiredDatasetIds =
                    List.copyOf(Objects.requireNonNull(requiredDatasetIds, "requiredDatasetIds"));
            formulaNodes = List.copyOf(Objects.requireNonNull(formulaNodes, "formulaNodes"));
        }
    }

    public record FormulaNode(
            @JsonProperty("node_id") @NotBlank @Size(max = 128) String nodeId,
            @NotNull FormulaNodeType type,
            @JsonProperty("field_id") @Size(max = 128) String fieldId,
            @JsonProperty("referenced_metric_id") @Size(max = 128) String referencedMetricId,
            @JsonProperty("constant_value") BigDecimal constantValue,
            @JsonProperty("aggregate_function") AggregateFunction aggregateFunction,
            @JsonProperty("left_node_id") @Size(max = 128) String leftNodeId,
            @JsonProperty("right_node_id") @Size(max = 128) String rightNodeId) {}

    public record Dimension(
            @JsonProperty("dimension_id") @NotBlank @Size(max = 128) String dimensionId,
            @JsonProperty("domain_id") @NotBlank @Size(max = 128) String domainId,
            @JsonProperty("dataset_id") @NotBlank @Size(max = 128) String datasetId,
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @JsonProperty("display_name") @NotBlank @Size(max = 128) String displayName,
            @NotNull DataType dataType,
            @JsonProperty("enum_set_id") @Size(max = 128) String enumSetId,
            @JsonProperty("time_dimension") boolean timeDimension,
            @NotNull Classification classification) {}

    public record EnumSetDefinition(
            @JsonProperty("enum_set_id") @NotBlank @Size(max = 128) String enumSetId,
            @NotNull @Valid @Size(min = 1, max = 256) List<EnumValue> values) {

        public EnumSetDefinition {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record EnumValue(
            @NotBlank @Size(max = 128) String value,
            @JsonProperty("display_name") @NotBlank @Size(max = 128) String displayName) {}

    public record Term(
            @JsonProperty("term_id") @NotBlank @Size(max = 128) String termId,
            @NotBlank @Size(max = 128) String term,
            @JsonProperty("asset_id") @NotBlank @Size(max = 128) String assetId) {}

    public record Join(
            @JsonProperty("join_id") @NotBlank @Size(max = 128) String joinId,
            @JsonProperty("left_dataset_id") @NotBlank @Size(max = 128) String leftDatasetId,
            @JsonProperty("left_field_id") @NotBlank @Size(max = 128) String leftFieldId,
            @JsonProperty("right_dataset_id") @NotBlank @Size(max = 128) String rightDatasetId,
            @JsonProperty("right_field_id") @NotBlank @Size(max = 128) String rightFieldId,
            @NotNull JoinCardinality cardinality) {}
}
