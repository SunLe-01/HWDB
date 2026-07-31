package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record QueryCancellationRequest(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId,
        @JsonProperty("trace_id") @NotNull @Pattern(regexp = "^[0-9a-f]{32}$") String traceId,
        @JsonProperty("target_request_id")
                @NotNull
                @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String targetRequestId,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @JsonProperty("service_identity") @NotBlank @Size(max = 128) String serviceIdentity,
        @JsonProperty("issued_at") @NotNull Instant issuedAt,
        @JsonProperty("expires_at") @NotNull Instant expiresAt) {

    public QueryCancellationRequest {
        if (issuedAt != null && expiresAt != null && !expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("expiresAt must be after issuedAt");
        }
    }
}
