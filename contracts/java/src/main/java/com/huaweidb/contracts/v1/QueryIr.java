package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record QueryIr(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("ir_version") @NotNull @Pattern(regexp = "1\\.0") String irVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @JsonProperty("metric_ids") @NotNull @Size(min = 1, max = 32)
                List<@NotBlank @Size(max = 128) String> metricIds,
        @JsonProperty("dimension_ids") @NotNull @Size(max = 32)
                List<@NotBlank @Size(max = 128) String> dimensionIds,
        @NotNull @Valid @Size(max = 100) List<QueryFilter> filters,
        @Min(1) @Max(10000) int limit,
        @JsonProperty("domain_ids") @Size(max = 8)
                List<@NotBlank @Size(max = 128) String> domainIds,
        @JsonProperty("time_range") @Valid TimeRange timeRange,
        @Valid Comparison comparison,
        @NotNull @Valid @Size(max = 32) List<QuerySort> sorts,
        @JsonProperty("top_n") @Min(1) @Max(1000) Integer topN,
        @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal confidence,
        @JsonProperty("clarification_state") ClarificationState clarificationState,
        @NotNull @Valid @Size(max = 16) List<Ambiguity> ambiguities) {

    public QueryIr {
        metricIds = List.copyOf(Objects.requireNonNull(metricIds, "metricIds"));
        dimensionIds = List.copyOf(Objects.requireNonNull(dimensionIds, "dimensionIds"));
        filters = List.copyOf(Objects.requireNonNull(filters, "filters"));
        domainIds = domainIds == null ? List.of() : List.copyOf(domainIds);
        sorts = sorts == null ? List.of() : List.copyOf(sorts);
        ambiguities = ambiguities == null ? List.of() : List.copyOf(ambiguities);
    }

    public QueryIr(
            String contractVersion,
            String irVersion,
            String queryId,
            String semanticModelVersion,
            List<String> metricIds,
            List<String> dimensionIds,
            List<QueryFilter> filters,
            int limit) {
        this(
                contractVersion,
                irVersion,
                queryId,
                semanticModelVersion,
                metricIds,
                dimensionIds,
                filters,
                limit,
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                ClarificationState.READY,
                List.of());
    }

    public enum FilterOperator {
        EQ,
        NE,
        GT,
        GTE,
        LT,
        LTE,
        IN,
        BETWEEN
    }

    public enum DataType {
        STRING,
        INTEGER,
        DECIMAL,
        DATE,
        TIMESTAMP,
        BOOLEAN
    }

    public enum TimeGranularity {
        DAY,
        WEEK,
        MONTH,
        QUARTER,
        YEAR
    }

    public enum ComparisonType {
        PREVIOUS_PERIOD,
        YEAR_OVER_YEAR
    }

    public enum SortDirection {
        ASC,
        DESC
    }

    public enum ClarificationState {
        READY,
        REQUIRED,
        CONFIRMED
    }

    public enum AmbiguityType {
        METRIC,
        DOMAIN,
        SEMANTIC_VERSION
    }

    public record QueryFilter(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @NotNull FilterOperator operator,
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Size(max = 512) String> values) {

        public QueryFilter {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record TimeRange(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @NotNull LocalDate start,
            @NotNull LocalDate end,
            @JsonProperty("time_zone") @NotBlank @Size(max = 64) String timeZone,
            @NotNull TimeGranularity granularity) {}

    public record Comparison(@NotNull ComparisonType type, @Min(1) @Max(120) int offset) {}

    public record QuerySort(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @NotNull SortDirection direction) {}

    public record Ambiguity(
            @NotNull AmbiguityType type,
            @JsonProperty("candidate_ids") @NotNull @Size(min = 2, max = 16)
                    List<@NotBlank @Size(max = 128) String> candidateIds) {

        public Ambiguity {
            candidateIds = List.copyOf(Objects.requireNonNull(candidateIds, "candidateIds"));
        }
    }
}
