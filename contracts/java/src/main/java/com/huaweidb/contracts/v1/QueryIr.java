package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
        @Min(1) @Max(10000) int limit) {

    public QueryIr {
        metricIds = List.copyOf(Objects.requireNonNull(metricIds, "metricIds"));
        dimensionIds = List.copyOf(Objects.requireNonNull(dimensionIds, "dimensionIds"));
        filters = List.copyOf(Objects.requireNonNull(filters, "filters"));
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

    public record QueryFilter(
            @JsonProperty("field_id") @NotBlank @Size(max = 128) String fieldId,
            @NotNull FilterOperator operator,
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Size(max = 512) String> values) {

        public QueryFilter {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }
}
