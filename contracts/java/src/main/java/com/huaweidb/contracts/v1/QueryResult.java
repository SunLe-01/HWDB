package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record QueryResult(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("generated_at") @NotNull Instant generatedAt,
        @NotNull Presentation presentation,
        @Size(max = 4096) String summary,
        @NotNull @Valid @Size(max = 256) List<ResultColumn> columns,
        @NotNull @Valid @Size(max = 10000) List<ResultRow> rows) {

    public QueryResult {
        columns = List.copyOf(Objects.requireNonNull(columns, "columns"));
        rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
    }

    public enum Presentation {
        TABLE,
        TEXT,
        BAR,
        LINE,
        PIE,
        KPI
    }

    public enum DataType {
        STRING,
        INTEGER,
        DECIMAL,
        BOOLEAN,
        DATE,
        TIMESTAMP
    }

    public record ResultColumn(
            @JsonProperty("column_id") @NotBlank @Size(max = 128) String columnId,
            @NotBlank @Size(max = 256) String label,
            @JsonProperty("data_type") @NotNull DataType dataType,
            boolean masked) {}

    public record ResultCell(
            @JsonProperty("column_id") @NotBlank @Size(max = 128) String columnId,
            @Size(max = 4096) String value) {}

    public record ResultRow(@NotNull @Valid @Size(max = 256) List<ResultCell> cells) {
        public ResultRow {
            cells = List.copyOf(Objects.requireNonNull(cells, "cells"));
        }
    }
}
