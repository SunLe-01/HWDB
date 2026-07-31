package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record QuerySubmissionRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("idempotency_key")
                @NotBlank
                @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{7,127}$")
                String idempotencyKey,
        @JsonProperty("conversation_id") @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String conversationId,
        @JsonProperty("semantic_model_version") @NotBlank @Size(max = 64)
                String semanticModelVersion,
        @NotBlank @Size(max = 2000) String question) {}
