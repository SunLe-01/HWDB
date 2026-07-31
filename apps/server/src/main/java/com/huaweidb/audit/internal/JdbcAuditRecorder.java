package com.huaweidb.audit.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.observability.OperationalMetrics;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

final class JdbcAuditRecorder implements AuditRecorder {

    private static final String INSERT_EVENT =
            """
            INSERT INTO audit.audit_events
                (event_id, contract_version, request_id, trace_id, occurred_at, event_type,
                 actor_id, outcome, resource_type, resource_id)
            VALUES
                (:eventId, :contractVersion, :requestId, :traceId, :occurredAt, :eventType,
                 :actorId, :outcome, :resourceType, :resourceId)
            """;
    private static final String INSERT_ATTRIBUTE =
            """
            INSERT INTO audit.audit_event_attributes
                (event_id, attribute_name, attribute_value)
            VALUES (:eventId, :attributeName, :attributeValue)
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final RequestContextAccessor requestContextAccessor;
    private final OperationalMetrics operationalMetrics;
    private final ObservationRegistry observationRegistry;

    JdbcAuditRecorder(
            HikariDataSource dataSource,
            RequestContextAccessor requestContextAccessor,
            OperationalMetrics operationalMetrics,
            ObservationRegistry observationRegistry) {
        this.jdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        this.transactionTemplate =
                new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.requestContextAccessor = requestContextAccessor;
        this.operationalMetrics = operationalMetrics;
        this.observationRegistry = observationRegistry;
    }

    @Override
    public void record(AuditRecord record) {
        RequestContext context = requestContextAccessor.requireCurrent();
        AuditEvent event =
                new AuditEvent(
                        ContractVersions.V1,
                        UUID.randomUUID().toString(),
                        context.requestId(),
                        context.traceId(),
                        Instant.now(),
                        record.eventType(),
                        record.actorId(),
                        record.outcome(),
                        record.resourceType(),
                        record.resourceId(),
                        record.attributes());

        Observation observation = startObservation(record, observationRegistry);
        try (Observation.Scope ignored = observation.openScope()) {
            transactionTemplate.executeWithoutResult(
                    transaction -> {
                        jdbcTemplate.update(INSERT_EVENT, eventParameters(event));
                        for (AuditEvent.AuditAttribute attribute : event.attributes()) {
                            jdbcTemplate.update(
                                    INSERT_ATTRIBUTE,
                                    Map.of(
                                            "eventId",
                                            event.eventId(),
                                            "attributeName",
                                            attribute.name(),
                                            "attributeValue",
                                            attribute.value()));
                        }
                    });
            operationalMetrics.auditPersisted(record);
        } catch (RuntimeException exception) {
            observation.error(exception);
            operationalMetrics.auditFailed(record);
            throw exception;
        } finally {
            observation.stop();
        }
    }

    static Observation startObservation(
            AuditRecord record, ObservationRegistry observationRegistry) {
        return Observation.createNotStarted("huaweidb.audit.write", observationRegistry)
                .lowCardinalityKeyValue("event.type", record.eventType().name())
                .lowCardinalityKeyValue("module.key", "none")
                .lowCardinalityKeyValue("outcome", record.outcome().name())
                .start();
    }

    private static MapSqlParameterSource eventParameters(AuditEvent event) {
        return new MapSqlParameterSource()
                .addValue("eventId", event.eventId())
                .addValue("contractVersion", event.contractVersion())
                .addValue("requestId", event.requestId())
                .addValue("traceId", event.traceId())
                .addValue(
                        "occurredAt", OffsetDateTime.ofInstant(event.occurredAt(), ZoneOffset.UTC))
                .addValue("eventType", event.eventType().name())
                .addValue("actorId", event.actorId())
                .addValue("outcome", event.outcome().name())
                .addValue("resourceType", event.resourceType())
                .addValue("resourceId", event.resourceId());
    }
}
