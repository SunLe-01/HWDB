package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record PolicyDecision(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("decision_id") @NotBlank @Size(max = 128) String decisionId,
        @NotNull Effect effect,
        @JsonProperty("subject_id") @NotBlank @Size(max = 128) String subjectId,
        @JsonProperty("policy_version") @NotBlank @Size(max = 64) String policyVersion,
        @JsonProperty("reason_codes") @NotNull @Size(max = 32)
                List<@NotBlank @Size(max = 64) String> reasonCodes,
        @NotNull @Valid @Size(max = 128) List<PolicyObligation> obligations) {

    public PolicyDecision {
        reasonCodes = List.copyOf(Objects.requireNonNull(reasonCodes, "reasonCodes"));
        obligations = List.copyOf(Objects.requireNonNull(obligations, "obligations"));
    }

    public enum Effect {
        ALLOW,
        DENY
    }

    public enum ObligationType {
        ROW_FILTER,
        COLUMN_MASK,
        MAX_ROWS,
        AUDIT_REQUIRED
    }

    public record PolicyObligation(
            @NotNull ObligationType type,
            @JsonProperty("resource_id") @NotBlank @Size(max = 128) String resourceId,
            @Size(max = 512) String value) {}
}
