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

public record ExecuteApprovedQuery(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId,
        @JsonProperty("trace_id") @NotNull @Pattern(regexp = "^[0-9a-f]{32}$") String traceId,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("service_identity") @NotBlank @Size(max = 128) String serviceIdentity,
        @JsonProperty("subject_id") @NotBlank @Size(max = 128) String subjectId,
        @JsonProperty("authorization_scope_hash") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                String authorizationScopeHash,
        @JsonProperty("domain_id") @NotBlank @Size(max = 128) String domainId,
        @JsonProperty("engine_id") @NotBlank @Size(max = 64) String engineId,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @JsonProperty("policy_version") @NotBlank @Size(max = 64) String policyVersion,
        @JsonProperty("ir_hash") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String irHash,
        @JsonProperty("ast_hash") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String astHash,
        @NotBlank @Size(max = 65535) String sql,
        @NotNull @Valid @Size(max = 512) List<QueryParameter> parameters,
        @JsonProperty("referenced_tables") @NotNull @Size(min = 1, max = 128)
                List<@NotBlank @Size(max = 256) String> referencedTables,
        @JsonProperty("referenced_columns") @NotNull @Size(min = 1, max = 2048)
                List<@NotBlank @Size(max = 256) String> referencedColumns,
        @JsonProperty("allowed_functions") @NotNull @Size(max = 64)
                List<@NotBlank @Size(max = 64) String> allowedFunctions,
        @JsonProperty("masked_output_ids") @NotNull @Size(max = 256)
                List<@NotBlank @Size(max = 128) String> maskedOutputIds,
        @JsonProperty("timeout_ms") @Min(100) @Max(120000) long timeoutMs,
        @JsonProperty("max_rows") @Min(1) @Max(10000) long maxRows,
        @JsonProperty("max_cost") @Min(1) long maxCost,
        @JsonProperty("estimated_cost") @Min(1) long estimatedCost,
        @JsonProperty("issued_at") @NotNull Instant issuedAt,
        @JsonProperty("expires_at") @NotNull Instant expiresAt) {

    public ExecuteApprovedQuery {
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        referencedTables =
                List.copyOf(Objects.requireNonNull(referencedTables, "referencedTables"));
        referencedColumns =
                List.copyOf(Objects.requireNonNull(referencedColumns, "referencedColumns"));
        allowedFunctions =
                List.copyOf(Objects.requireNonNull(allowedFunctions, "allowedFunctions"));
        maskedOutputIds = List.copyOf(Objects.requireNonNull(maskedOutputIds, "maskedOutputIds"));
        if (issuedAt != null && expiresAt != null && !expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("expiresAt must be after issuedAt");
        }
    }

    /**
     * Source-compatible constructor for trusted in-process fixtures created before HDB-080. JSON
     * contracts always require the explicit authorization scope, engine, and cost values.
     */
    @SuppressWarnings("ParameterNumber")
    public ExecuteApprovedQuery(
            String contractVersion,
            String requestId,
            String traceId,
            String queryId,
            String serviceIdentity,
            String subjectId,
            String domainId,
            String semanticModelVersion,
            String policyVersion,
            String irHash,
            String astHash,
            String sql,
            List<QueryParameter> parameters,
            List<String> referencedTables,
            List<String> referencedColumns,
            List<String> allowedFunctions,
            List<String> maskedOutputIds,
            long timeoutMs,
            long maxRows,
            long maxCost,
            Instant issuedAt,
            Instant expiresAt) {
        this(
                contractVersion,
                requestId,
                traceId,
                queryId,
                serviceIdentity,
                subjectId,
                "0".repeat(64),
                domainId,
                "mysql-primary",
                semanticModelVersion,
                policyVersion,
                irHash,
                astHash,
                sql,
                parameters,
                referencedTables,
                referencedColumns,
                allowedFunctions,
                maskedOutputIds,
                timeoutMs,
                maxRows,
                maxCost,
                maxCost,
                issuedAt,
                expiresAt);
    }

    public record QueryParameter(
            @Min(0) int index,
            @JsonProperty("data_type") @NotNull ParameterType dataType,
            @Size(max = 4096) String value) {}

    public enum ParameterType {
        STRING,
        INTEGER,
        DECIMAL,
        BOOLEAN,
        DATE,
        TIMESTAMP
    }
}
