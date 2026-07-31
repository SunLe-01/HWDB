package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record QuerySession(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("conversation_id") @NotBlank @Size(max = 128) String conversationId,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @NotBlank @Size(max = 2000) String question,
        @NotNull State state,
        @Min(1) long sequence,
        @JsonProperty("created_at") @NotNull Instant createdAt,
        @JsonProperty("updated_at") @NotNull Instant updatedAt,
        @Valid QueryValidationResult validation,
        @Valid ApprovedQueryResult execution,
        @JsonProperty("result_metadata") @Valid ResultMetadata resultMetadata,
        @Valid Failure failure) {

    public enum State {
        SUBMITTED,
        GENERATING_IR,
        CLARIFICATION_REQUIRED,
        REJECTED,
        COMPILING,
        APPLYING_POLICY,
        EXECUTING,
        COMPLETED,
        CANCELLED,
        FAILED
    }

    public record ResultMetadata(
            @JsonProperty("metric_ids") @NotNull @Size(max = 32) List<String> metricIds,
            @JsonProperty("dimension_ids") @NotNull @Size(max = 64) List<String> dimensionIds,
            @JsonProperty("time_range_start") LocalDate timeRangeStart,
            @JsonProperty("time_range_end") LocalDate timeRangeEnd,
            @JsonProperty("policy_version") @NotBlank @Size(max = 64) String policyVersion,
            @JsonProperty("masked_output_ids") @NotNull @Size(max = 128)
                    List<String> maskedOutputIds,
            @JsonProperty("export_allowed") boolean exportAllowed,
            @JsonProperty("refreshed_at") @NotNull Instant refreshedAt) {

        public ResultMetadata {
            metricIds = List.copyOf(Objects.requireNonNull(metricIds, "metricIds"));
            dimensionIds = List.copyOf(Objects.requireNonNull(dimensionIds, "dimensionIds"));
            maskedOutputIds =
                    List.copyOf(Objects.requireNonNull(maskedOutputIds, "maskedOutputIds"));
        }
    }

    public record Failure(
            @JsonProperty("error_code") @NotNull ErrorCode errorCode,
            @JsonProperty("reason_code") @NotBlank @Size(max = 64) String reasonCode,
            boolean retryable) {}
}
