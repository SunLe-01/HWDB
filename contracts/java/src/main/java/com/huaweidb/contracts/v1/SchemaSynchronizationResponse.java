package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record SchemaSynchronizationResponse(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("data_source_id") @NotBlank @Size(max = 128) String dataSourceId,
        @JsonProperty("snapshot_fingerprint") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                String snapshotFingerprint,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @NotNull Status status,
        @JsonProperty("table_count") @Min(0) int tableCount,
        @JsonProperty("column_count") @Min(0) int columnCount,
        @JsonProperty("synchronized_at") @NotNull Instant synchronizedAt) {

    public enum Status {
        UPDATED,
        UNCHANGED
    }
}
