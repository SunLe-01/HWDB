package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record QueryValidationResult(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @NotNull Status status,
        @JsonProperty("normalized_ir") @Valid QueryIr normalizedIr,
        @JsonProperty("ir_hash") @Pattern(regexp = "^[0-9a-f]{64}$") String irHash,
        @Valid ClarificationRequest clarification,
        @JsonProperty("reason_codes") @NotNull @Size(max = 32)
                List<@NotBlank @Size(max = 64) String> reasonCodes,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @JsonProperty("policy_version") @Size(max = 64) String policyVersion) {

    public QueryValidationResult {
        reasonCodes = List.copyOf(Objects.requireNonNull(reasonCodes, "reasonCodes"));
    }

    public enum Status {
        VALID,
        CLARIFICATION_REQUIRED,
        REJECTED
    }
}
