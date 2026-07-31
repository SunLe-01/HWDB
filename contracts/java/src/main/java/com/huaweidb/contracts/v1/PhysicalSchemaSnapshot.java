package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record PhysicalSchemaSnapshot(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("data_source_id") @NotBlank @Size(max = 128) String dataSourceId,
        @JsonProperty("snapshot_fingerprint") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                String snapshotFingerprint,
        @JsonProperty("captured_at") @NotNull Instant capturedAt,
        @NotNull @Valid @Size(max = 2048) List<SchemaTable> tables) {

    public PhysicalSchemaSnapshot {
        tables = List.copyOf(Objects.requireNonNull(tables, "tables"));
    }

    public record SchemaTable(
            @NotBlank @Size(max = 128) String schema,
            @NotBlank @Size(max = 128) String name,
            @NotBlank @Size(max = 32) String type,
            @Size(max = 512) String comment,
            @JsonProperty("asset_fingerprint") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                    String assetFingerprint,
            @NotNull @Valid @Size(max = 4096) List<SchemaColumn> columns,
            @NotNull @Valid @Size(max = 1024) List<SchemaIndex> indexes) {

        public SchemaTable {
            columns = List.copyOf(Objects.requireNonNull(columns, "columns"));
            indexes = List.copyOf(Objects.requireNonNull(indexes, "indexes"));
        }
    }

    public record SchemaColumn(
            @NotBlank @Size(max = 128) String name,
            @JsonProperty("jdbc_type") int jdbcType,
            @JsonProperty("type_name") @NotBlank @Size(max = 128) String typeName,
            @JsonProperty("ordinal_position") @Min(1) @Max(65535) int ordinalPosition,
            boolean nullable,
            @JsonProperty("column_size") @Min(0) long columnSize,
            @JsonProperty("decimal_digits") @Min(0) int decimalDigits,
            @Size(max = 512) String comment,
            @JsonProperty("asset_fingerprint") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                    String assetFingerprint) {}

    public record SchemaIndex(
            @NotBlank @Size(max = 128) String name,
            boolean unique,
            @NotNull @Size(min = 1, max = 64) List<@NotBlank @Size(max = 128) String> columns,
            @JsonProperty("asset_fingerprint") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                    String assetFingerprint) {

        public SchemaIndex {
            columns = List.copyOf(Objects.requireNonNull(columns, "columns"));
        }
    }
}
