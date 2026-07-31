package com.huaweidb.observability.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.config.ObservabilityProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class MicrometerOperationalMetricsTests {

    @Test
    void recordsLowCardinalityModelAndAuditMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        MicrometerOperationalMetrics metrics =
                new MicrometerOperationalMetrics(
                        registry,
                        new ObservabilityProperties(
                                Duration.ofDays(180),
                                Duration.ofHours(24),
                                5000,
                                new BigDecimal("0.01"),
                                20));
        AuditRecord record =
                new AuditRecord(
                        AuditEvent.EventType.MODEL_INVOCATION,
                        "subject-1",
                        AuditEvent.Outcome.SUCCESS,
                        "model_generation",
                        "query-1",
                        List.of(
                                new AuditEvent.AuditAttribute("input_tokens", "120"),
                                new AuditEvent.AuditAttribute("output_tokens", "30"),
                                new AuditEvent.AuditAttribute("duration_ms", "450")));

        metrics.auditPersisted(record);
        metrics.auditFailed(record);

        assertThat(
                        registry.get("huaweidb.audit.events")
                                .tags("event_type", "MODEL_INVOCATION", "outcome", "SUCCESS")
                                .counter()
                                .count())
                .isEqualTo(1);
        assertThat(
                        registry.get("huaweidb.model.tokens")
                                .tag("direction", "input")
                                .summary()
                                .totalAmount())
                .isEqualTo(120);
        assertThat(registry.get("huaweidb.audit.write.failures").counter().count()).isEqualTo(1);
    }
}
