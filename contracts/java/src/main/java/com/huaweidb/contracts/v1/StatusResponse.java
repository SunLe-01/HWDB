package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StatusResponse(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @NotBlank @Pattern(regexp = "huaweidb-server") String service,
        @NotBlank @Pattern(regexp = "ok") String status,
        @NotBlank @Size(max = 32) String version,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId) {}
