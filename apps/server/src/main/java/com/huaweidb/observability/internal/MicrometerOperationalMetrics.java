package com.huaweidb.observability.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.config.ObservabilityProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.observability.OperationalMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
final class MicrometerOperationalMetrics implements OperationalMetrics {

    private final MeterRegistry registry;
    private final Counter auditFailures;

    MicrometerOperationalMetrics(MeterRegistry registry, ObservabilityProperties properties) {
        this.registry = registry;
        this.auditFailures = Counter.builder("huaweidb.audit.write.failures").register(registry);
        Gauge.builder("huaweidb.slo.query.p95.target", properties::queryP95TargetMs)
                .baseUnit("milliseconds")
                .register(registry);
        Gauge.builder(
                        "huaweidb.slo.maximum.error.rate",
                        properties,
                        value -> value.maximumErrorRate().doubleValue())
                .register(registry);
        Gauge.builder("huaweidb.slo.concurrency.target", properties::concurrencyTarget)
                .register(registry);
    }

    @Override
    public void auditPersisted(AuditRecord record) {
        Counter.builder("huaweidb.audit.events")
                .tag("event_type", record.eventType().name())
                .tag("outcome", record.outcome().name())
                .register(registry)
                .increment();
        recordStageMetrics(record, attributes(record));
    }

    @Override
    public void auditFailed(AuditRecord record) {
        auditFailures.increment();
    }

    @Override
    public void auditRetentionDeleted(long count) {
        if (count > 0) {
            registry.counter("huaweidb.audit.retention.deleted").increment(count);
        }
    }

    private void recordStageMetrics(AuditRecord record, Map<String, String> attributes) {
        switch (record.eventType()) {
            case AUTHORIZATION ->
                    registry.counter(
                                    "huaweidb.policy.decisions",
                                    "outcome",
                                    record.outcome().name(),
                                    "cache_hit",
                                    attributes.getOrDefault("cache_hit", "unknown"))
                            .increment();
            case QUERY_IR_VALIDATION ->
                    registry.counter(
                                    "huaweidb.ir.validations",
                                    "status",
                                    attributes.getOrDefault("validation_outcome", "UNKNOWN"))
                            .increment();
            case MODEL_INVOCATION -> recordModel(attributes);
            case QUERY_EXECUTION -> recordExecution(attributes);
            case QUERY_ORCHESTRATION ->
                    registry.counter(
                                    "huaweidb.query.states",
                                    "state",
                                    attributes.getOrDefault("state", "UNKNOWN"),
                                    "outcome",
                                    record.outcome().name())
                            .increment();
            default -> {
                // The generic audit event counter covers stages without numeric payloads.
            }
        }
    }

    private void recordModel(Map<String, String> attributes) {
        summary("huaweidb.model.tokens", "direction", "input")
                .record(number(attributes.get("input_tokens")));
        summary("huaweidb.model.tokens", "direction", "output")
                .record(number(attributes.get("output_tokens")));
        summary("huaweidb.model.duration", null, null)
                .record(number(attributes.get("duration_ms")));
    }

    private void recordExecution(Map<String, String> attributes) {
        summary("huaweidb.query.rows", null, null).record(number(attributes.get("row_count")));
        summary("huaweidb.query.scanned.rows", null, null)
                .record(number(attributes.get("scanned_rows")));
        summary("huaweidb.query.execution.duration", null, null)
                .record(number(attributes.get("duration_ms")));
        registry.counter(
                        "huaweidb.query.execution.cache",
                        "hit",
                        attributes.getOrDefault("cache_hit", "unknown"))
                .increment();
    }

    private DistributionSummary summary(String name, String tagName, String tagValue) {
        DistributionSummary.Builder builder = DistributionSummary.builder(name);
        if (tagName != null) {
            builder.tag(tagName, tagValue);
        }
        return builder.register(registry);
    }

    private static double number(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(value));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Map<String, String> attributes(AuditRecord record) {
        return record.attributes().stream()
                .collect(
                        Collectors.toUnmodifiableMap(
                                AuditEvent.AuditAttribute::name, AuditEvent.AuditAttribute::value));
    }
}
