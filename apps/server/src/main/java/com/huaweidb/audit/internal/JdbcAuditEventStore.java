package com.huaweidb.audit.internal;

import com.huaweidb.audit.AuditEventStore;
import com.huaweidb.audit.AuditSearchCriteria;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.AuditEventPage;
import com.huaweidb.contracts.v1.ContractVersions;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

final class JdbcAuditEventStore implements AuditEventStore {

    private static final String SEARCH_EVENTS =
            """
            SELECT event_id, contract_version, request_id, trace_id, occurred_at, event_type,
                   actor_id, outcome, resource_type, resource_id
            FROM audit.audit_events
            WHERE (:filterRequest = FALSE OR request_id = :requestId)
              AND (:filterActor = FALSE OR actor_id = :actorId)
              AND (:filterType = FALSE OR event_type = :eventType)
              AND (:filterOutcome = FALSE OR outcome = :outcome)
              AND (:filterAfter = FALSE OR occurred_at >= :occurredAfter)
              AND (:filterBefore = FALSE OR occurred_at < :occurredBefore)
              AND (:filterCursor = FALSE OR occurred_at < :cursorTime
                   OR (occurred_at = :cursorTime AND event_id < :cursorEventId))
            ORDER BY occurred_at DESC, event_id DESC
            LIMIT :fetchSize
            """;
    private static final String SEARCH_ATTRIBUTES =
            """
            SELECT event_id, attribute_name, attribute_value
            FROM audit.audit_event_attributes
            WHERE event_id IN (:eventIds)
            ORDER BY event_id, attribute_name
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    JdbcAuditEventStore(HikariDataSource dataSource) {
        this.jdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        this.transactionTemplate =
                new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.transactionTemplate.setReadOnly(true);
    }

    @Override
    public AuditEventPage search(AuditSearchCriteria criteria) {
        Cursor cursor = decodeCursor(criteria.cursor());
        List<EventRow> rows =
                transactionTemplate.execute(
                        ignored ->
                                jdbcTemplate.query(
                                        SEARCH_EVENTS,
                                        parameters(criteria, cursor),
                                        (resultSet, rowNumber) ->
                                                new EventRow(
                                                        resultSet.getString("event_id"),
                                                        resultSet.getString("contract_version"),
                                                        resultSet.getString("request_id"),
                                                        resultSet.getString("trace_id"),
                                                        resultSet
                                                                .getObject(
                                                                        "occurred_at",
                                                                        OffsetDateTime.class)
                                                                .toInstant(),
                                                        AuditEvent.EventType.valueOf(
                                                                resultSet.getString("event_type")),
                                                        resultSet.getString("actor_id"),
                                                        AuditEvent.Outcome.valueOf(
                                                                resultSet.getString("outcome")),
                                                        resultSet.getString("resource_type"),
                                                        resultSet.getString("resource_id"))));
        if (rows == null || rows.isEmpty()) {
            return new AuditEventPage(ContractVersions.V1, List.of(), null);
        }
        boolean hasNext = rows.size() > criteria.pageSize();
        List<EventRow> pageRows =
                hasNext ? List.copyOf(rows.subList(0, criteria.pageSize())) : List.copyOf(rows);
        Map<String, List<AuditEvent.AuditAttribute>> attributes = attributes(pageRows);
        List<AuditEvent> events =
                pageRows.stream()
                        .map(row -> row.event(attributes.getOrDefault(row.eventId(), List.of())))
                        .toList();
        String nextCursor = hasNext ? encodeCursor(pageRows.getLast()) : null;
        return new AuditEventPage(ContractVersions.V1, events, nextCursor);
    }

    @Override
    public long deleteBefore(Instant cutoff) {
        TransactionTemplate writeTransaction =
                new TransactionTemplate(transactionTemplate.getTransactionManager());
        Long deleted =
                writeTransaction.execute(
                        ignored -> {
                            Map<String, Object> parameters =
                                    Map.of(
                                            "cutoff",
                                            OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC));
                            jdbcTemplate.update(
                                    """
                                    DELETE FROM audit.audit_event_attributes
                                    WHERE event_id IN (
                                        SELECT event_id FROM audit.audit_events
                                        WHERE occurred_at < :cutoff)
                                    """,
                                    parameters);
                            return (long)
                                    jdbcTemplate.update(
                                            "DELETE FROM audit.audit_events"
                                                    + " WHERE occurred_at < :cutoff",
                                            parameters);
                        });
        return deleted == null ? 0 : deleted;
    }

    private Map<String, List<AuditEvent.AuditAttribute>> attributes(List<EventRow> rows) {
        List<String> eventIds = rows.stream().map(EventRow::eventId).toList();
        Map<String, List<AuditEvent.AuditAttribute>> values = new LinkedHashMap<>();
        List<AttributeRow> attributeRows =
                jdbcTemplate.query(
                        SEARCH_ATTRIBUTES,
                        Map.of("eventIds", eventIds),
                        (resultSet, rowNumber) ->
                                new AttributeRow(
                                        resultSet.getString("event_id"),
                                        resultSet.getString("attribute_name"),
                                        resultSet.getString("attribute_value")));
        attributeRows.forEach(
                row ->
                        values.computeIfAbsent(row.eventId(), ignored -> new ArrayList<>())
                                .add(new AuditEvent.AuditAttribute(row.name(), row.value())));
        return values;
    }

    private static MapSqlParameterSource parameters(AuditSearchCriteria criteria, Cursor cursor) {
        return new MapSqlParameterSource()
                .addValue("filterRequest", criteria.requestId() != null)
                .addValue("requestId", criteria.requestId() == null ? "" : criteria.requestId())
                .addValue("filterActor", criteria.actorId() != null)
                .addValue("actorId", criteria.actorId() == null ? "" : criteria.actorId())
                .addValue("filterType", criteria.eventType() != null)
                .addValue(
                        "eventType",
                        criteria.eventType() == null ? "" : criteria.eventType().name())
                .addValue("filterOutcome", criteria.outcome() != null)
                .addValue("outcome", criteria.outcome() == null ? "" : criteria.outcome().name())
                .addValue("filterAfter", criteria.occurredAfter() != null)
                .addValue("occurredAfter", offset(criteria.occurredAfter(), Instant.EPOCH))
                .addValue("filterBefore", criteria.occurredBefore() != null)
                .addValue("occurredBefore", offset(criteria.occurredBefore(), Instant.EPOCH))
                .addValue("filterCursor", cursor != null)
                .addValue(
                        "cursorTime",
                        offset(cursor == null ? null : cursor.occurredAt(), Instant.EPOCH))
                .addValue("cursorEventId", cursor == null ? "" : cursor.eventId())
                .addValue("fetchSize", criteria.pageSize() + 1);
    }

    private static OffsetDateTime offset(Instant value, Instant fallback) {
        return OffsetDateTime.ofInstant(value == null ? fallback : value, ZoneOffset.UTC);
    }

    private static String encodeCursor(EventRow row) {
        String value = row.occurredAt() + "|" + row.eventId();
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String encoded) {
        if (encoded == null) {
            return null;
        }
        try {
            String value =
                    new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            int separator = value.indexOf('|');
            if (separator < 1 || separator == value.length() - 1) {
                throw new IllegalArgumentException("Invalid audit cursor");
            }
            String eventId = value.substring(separator + 1);
            if (eventId.length() > 128 || eventId.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid audit cursor");
            }
            return new Cursor(Instant.parse(value.substring(0, separator)), eventId);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid audit cursor", exception);
        }
    }

    private record Cursor(Instant occurredAt, String eventId) {}

    private record AttributeRow(String eventId, String name, String value) {}

    private record EventRow(
            String eventId,
            String contractVersion,
            String requestId,
            String traceId,
            Instant occurredAt,
            AuditEvent.EventType eventType,
            String actorId,
            AuditEvent.Outcome outcome,
            String resourceType,
            String resourceId) {

        AuditEvent event(List<AuditEvent.AuditAttribute> attributes) {
            return new AuditEvent(
                    contractVersion,
                    eventId,
                    requestId,
                    traceId,
                    occurredAt,
                    eventType,
                    actorId,
                    outcome,
                    resourceType,
                    resourceId,
                    attributes);
        }
    }
}
