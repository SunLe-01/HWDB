package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record ApprovedQueryResult(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("generated_at") @NotNull Instant generatedAt,
        @NotNull @Valid QueryResult result,
        @NotNull @Valid ExecutionSummary summary,
        @JsonProperty("cache_hit") boolean cacheHit) {

    public record ExecutionSummary(
            @JsonProperty("data_source_id") @NotBlank @Size(max = 128) String dataSourceId,
            @JsonProperty("row_count") @Min(0) long rowCount,
            @JsonProperty("duration_ms") @Min(0) long durationMs,
            @JsonProperty("scanned_rows") @Min(0) Long scannedRows,
            boolean truncated) {}
}
