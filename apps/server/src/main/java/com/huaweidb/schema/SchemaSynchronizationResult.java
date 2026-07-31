package com.huaweidb.schema;

import java.time.Instant;
import java.util.Objects;

public record SchemaSynchronizationResult(
        String dataSourceId,
        String snapshotFingerprint,
        String semanticModelVersion,
        Status status,
        int tableCount,
        int columnCount,
        Instant synchronizedAt) {

    public SchemaSynchronizationResult {
        Objects.requireNonNull(dataSourceId, "dataSourceId");
        Objects.requireNonNull(snapshotFingerprint, "snapshotFingerprint");
        Objects.requireNonNull(semanticModelVersion, "semanticModelVersion");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(synchronizedAt, "synchronizedAt");
    }

    public enum Status {
        UPDATED,
        UNCHANGED
    }
}
