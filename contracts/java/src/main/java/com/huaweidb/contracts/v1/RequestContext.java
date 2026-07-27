package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record RequestContext(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId,
        @JsonProperty("trace_id") @NotNull @Pattern(regexp = "^[0-9a-f]{32}$") String traceId,
        @NotNull Caller caller,
        @NotBlank @Size(max = 35) String locale,
        @JsonProperty("requested_at") @NotNull Instant requestedAt,
        @JsonProperty("session_id") @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String sessionId) {

    public enum Caller {
        ANONYMOUS_HTTP,
        AUTHENTICATED_USER,
        INTERNAL_SERVICE,
        SCHEDULED_JOB,
        TEST
    }
}
