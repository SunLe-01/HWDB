package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record AuditEvent(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("event_id") @NotBlank @Size(max = 128) String eventId,
        @JsonProperty("request_id") @NotNull @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
                String requestId,
        @JsonProperty("trace_id") @NotNull @Pattern(regexp = "^[0-9a-f]{32}$") String traceId,
        @JsonProperty("occurred_at") @NotNull Instant occurredAt,
        @JsonProperty("event_type") @NotNull EventType eventType,
        @JsonProperty("actor_id") @Size(max = 128) String actorId,
        @NotNull Outcome outcome,
        @JsonProperty("resource_type") @NotBlank @Size(max = 64) String resourceType,
        @JsonProperty("resource_id") @NotBlank @Size(max = 128) String resourceId,
        @NotNull @Valid @Size(max = 128) List<AuditAttribute> attributes) {

    public AuditEvent {
        attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
    }

    public enum EventType {
        AUTHENTICATION,
        AUTHORIZATION,
        SCHEMA_RETRIEVAL,
        MODEL_INVOCATION,
        QUERY_IR_VALIDATION,
        QUERY_PLANNING,
        SQL_POLICY,
        QUERY_EXECUTION,
        QUERY_ORCHESTRATION,
        RESULT_ACCESS,
        EXPORT
    }

    public enum Outcome {
        SUCCESS,
        DENIED,
        FAILED
    }

    public record AuditAttribute(
            @NotBlank @Size(max = 64) String name, @NotNull @Size(max = 512) String value) {}
}
