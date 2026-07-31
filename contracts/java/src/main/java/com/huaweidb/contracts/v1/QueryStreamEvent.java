package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record QueryStreamEvent(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @JsonProperty("query_id") @NotBlank @Size(max = 128) String queryId,
        @Min(1) long sequence,
        @JsonProperty("event_type") @NotNull EventType eventType,
        @NotNull QuerySession.State state,
        @JsonProperty("occurred_at") @NotNull Instant occurredAt,
        @NotNull @Valid QuerySession snapshot) {

    public enum EventType {
        STATE_CHANGED,
        TERMINAL
    }
}
