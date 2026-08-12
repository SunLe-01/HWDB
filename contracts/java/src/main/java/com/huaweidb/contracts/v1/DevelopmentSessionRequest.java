package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record DevelopmentSessionRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @NotNull Role role) {

    public enum Role {
        SALES_ANALYST,
        REGION_MANAGER,
        DATA_ADMIN
    }
}
