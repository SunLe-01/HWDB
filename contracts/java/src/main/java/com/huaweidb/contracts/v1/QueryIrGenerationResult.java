package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record QueryIrGenerationResult(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @NotBlank @Size(max = 32) String provider,
        @NotBlank @Size(max = 128) String model,
        @JsonProperty("prompt_version") @NotBlank @Size(max = 64) String promptVersion,
        @JsonProperty("retrieval_version") @NotNull @Pattern(regexp = "^[0-9a-f]{64}$")
                String retrievalVersion,
        @JsonProperty("generated_at") @NotNull Instant generatedAt,
        @NotNull @Valid QueryValidationResult validation,
        @NotNull @Valid ModelUsage usage) {

    public record ModelUsage(
            @JsonProperty("input_tokens") @Min(0) long inputTokens,
            @JsonProperty("output_tokens") @Min(0) long outputTokens,
            @JsonProperty("total_tokens") @Min(0) long totalTokens) {}
}
