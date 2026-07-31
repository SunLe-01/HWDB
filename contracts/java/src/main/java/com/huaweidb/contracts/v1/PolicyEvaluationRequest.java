package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PolicyEvaluationRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @NotNull Action action,
        @NotBlank
                @Size(max = 128)
                @Pattern(
                        regexp = "^(domain|metric|dimension|table|column):[a-z][a-z0-9_.-]{0,126}$")
                String resource) {

    public enum Action {
        QUERY,
        EXPORT,
        SHARE,
        AUDIT
    }
}
