package com.huaweidb.audit.internal;

import com.huaweidb.audit.AuditEventStore;
import com.huaweidb.config.ObservabilityProperties;
import com.huaweidb.observability.OperationalMetrics;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class AuditRetentionJob {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditRetentionJob.class);

    private final AuditEventStore eventStore;
    private final OperationalMetrics operationalMetrics;
    private final ObservabilityProperties properties;
    private final Clock clock;

    @Autowired
    AuditRetentionJob(
            AuditEventStore eventStore,
            OperationalMetrics operationalMetrics,
            ObservabilityProperties properties) {
        this(eventStore, operationalMetrics, properties, Clock.systemUTC());
    }

    AuditRetentionJob(
            AuditEventStore eventStore,
            OperationalMetrics operationalMetrics,
            ObservabilityProperties properties,
            Clock clock) {
        this.eventStore = eventStore;
        this.operationalMetrics = operationalMetrics;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${huaweidb.observability.audit-cleanup-interval}")
    void deleteExpiredEvents() {
        Instant cutoff = Instant.now(clock).minus(properties.auditRetention());
        try {
            long deleted = eventStore.deleteBefore(cutoff);
            operationalMetrics.auditRetentionDeleted(deleted);
        } catch (RuntimeException exception) {
            LOGGER.error("Audit retention failed; existing evidence remains unchanged");
        }
    }
}
