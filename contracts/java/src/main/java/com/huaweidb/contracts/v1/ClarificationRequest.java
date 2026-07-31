package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record ClarificationRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("reason_codes") @NotNull @Size(min = 1, max = 16)
                List<@NotBlank @Size(max = 64) String> reasonCodes,
        @NotNull @Valid @Size(min = 1, max = 16) List<ClarificationQuestion> questions) {

    public ClarificationRequest {
        reasonCodes = List.copyOf(Objects.requireNonNull(reasonCodes, "reasonCodes"));
        questions = List.copyOf(Objects.requireNonNull(questions, "questions"));
    }

    public enum ClarificationType {
        MISSING_TIME_RANGE,
        METRIC_AMBIGUITY,
        MULTIPLE_DOMAINS,
        SEMANTIC_VERSION_AMBIGUITY,
        SCHEMA_CONTEXT_UNAVAILABLE
    }

    public record ClarificationQuestion(
            @JsonProperty("clarification_id") @NotBlank @Size(max = 128) String clarificationId,
            @NotNull ClarificationType type,
            @JsonProperty("candidate_ids") @NotNull @Size(max = 16)
                    List<@NotBlank @Size(max = 128) String> candidateIds) {

        public ClarificationQuestion {
            candidateIds = List.copyOf(Objects.requireNonNull(candidateIds, "candidateIds"));
        }
    }
}
