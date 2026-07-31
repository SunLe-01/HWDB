package com.huaweidb.audit;

import com.huaweidb.contracts.v1.AuditEvent;
import java.time.Instant;
import java.util.regex.Pattern;

public record AuditSearchCriteria(
        String requestId,
        String actorId,
        AuditEvent.EventType eventType,
        AuditEvent.Outcome outcome,
        Instant occurredAfter,
        Instant occurredBefore,
        String cursor,
        int pageSize) {

    private static final Pattern SAFE_REQUEST_ID =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    private static final Pattern SAFE_ACTOR_ID =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$");

    public AuditSearchCriteria {
        if (requestId != null && !SAFE_REQUEST_ID.matcher(requestId).matches()) {
            throw new IllegalArgumentException("Invalid audit request ID");
        }
        if (actorId != null && !SAFE_ACTOR_ID.matcher(actorId).matches()) {
            throw new IllegalArgumentException("Invalid audit actor ID");
        }
        if (occurredAfter != null
                && occurredBefore != null
                && !occurredAfter.isBefore(occurredBefore)) {
            throw new IllegalArgumentException("Invalid audit time range");
        }
        if (cursor != null && (cursor.isBlank() || cursor.length() > 512)) {
            throw new IllegalArgumentException("Invalid audit cursor");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new IllegalArgumentException("Invalid audit page size");
        }
    }
}
