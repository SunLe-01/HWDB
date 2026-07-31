package com.huaweidb.contracts.v1;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

public record AuditEventPage(
        @JsonProperty("contract_version") @NotNull @Pattern(regexp = "1\\.0")
                String contractVersion,
        @NotNull @Valid @Size(max = 100) List<AuditEvent> events,
        @JsonProperty("next_cursor") @Size(max = 512) String nextCursor) {

    public AuditEventPage {
        events = List.copyOf(Objects.requireNonNull(events, "events"));
    }
}
