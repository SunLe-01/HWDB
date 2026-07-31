package com.huaweidb.api.query;

import com.huaweidb.config.QueryOrchestrationProperties;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.QueryClarificationAnswer;
import com.huaweidb.contracts.v1.QuerySession;
import com.huaweidb.contracts.v1.QuerySessionList;
import com.huaweidb.contracts.v1.QueryStreamEvent;
import com.huaweidb.contracts.v1.QuerySubmissionRequest;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.orchestration.QueryEventSubscription;
import com.huaweidb.orchestration.QueryExport;
import com.huaweidb.orchestration.QueryOrchestrationException;
import com.huaweidb.orchestration.QueryOrchestrationService;
import com.huaweidb.requestcontext.RequestContextAccessor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/queries")
public class QueryOrchestrationController {

    private static final String QUERY_ID_PATTERN = "^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$";

    private final QueryOrchestrationService orchestrationService;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;
    private final QueryOrchestrationProperties properties;

    public QueryOrchestrationController(
            QueryOrchestrationService orchestrationService,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor,
            QueryOrchestrationProperties properties) {
        this.orchestrationService = orchestrationService;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
        this.properties = properties;
    }

    @PostMapping
    public ResponseEntity<QuerySession> submit(@Valid @RequestBody QuerySubmissionRequest request) {
        QuerySession session =
                orchestrationService.submit(
                        request,
                        subjectContextAccessor.requireCurrent(),
                        requestContextAccessor.requireCurrent());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(session);
    }

    @GetMapping
    public ResponseEntity<QuerySessionList> list() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(orchestrationService.list(subjectContextAccessor.requireCurrent()));
    }

    @GetMapping("/{queryId}")
    public ResponseEntity<QuerySession> get(
            @PathVariable @Pattern(regexp = QUERY_ID_PATTERN) String queryId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(orchestrationService.get(queryId, subjectContextAccessor.requireCurrent()));
    }

    @PostMapping("/{queryId}/clarifications")
    public ResponseEntity<QuerySession> clarify(
            @PathVariable @Pattern(regexp = QUERY_ID_PATTERN) String queryId,
            @Valid @RequestBody QueryClarificationAnswer answer) {
        QuerySession session =
                orchestrationService.clarify(
                        queryId,
                        answer,
                        subjectContextAccessor.requireCurrent(),
                        requestContextAccessor.requireCurrent());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(session);
    }

    @PostMapping("/{queryId}/cancel")
    public ResponseEntity<QuerySession> cancel(
            @PathVariable @Pattern(regexp = QUERY_ID_PATTERN) String queryId) {
        QuerySession session =
                orchestrationService.cancel(queryId, subjectContextAccessor.requireCurrent());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(session);
    }

    @GetMapping(path = "/{queryId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(
            @PathVariable @Pattern(regexp = QUERY_ID_PATTERN) String queryId,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long afterSequence = parseLastEventId(lastEventId);
        SubjectContext subject = subjectContextAccessor.requireCurrent();
        SseEmitter emitter = new SseEmitter(properties.emitterTimeout().toMillis());
        AtomicBoolean terminalSent = new AtomicBoolean();
        AtomicReference<QueryEventSubscription> subscription = new AtomicReference<>();
        Runnable disconnect =
                () -> {
                    QueryEventSubscription current = subscription.getAndSet(null);
                    if (current != null) {
                        current.close();
                    }
                    if (!terminalSent.get()) {
                        orchestrationService.cancelOnDisconnect(queryId, subject);
                    }
                };
        emitter.onCompletion(disconnect);
        emitter.onTimeout(
                () -> {
                    disconnect.run();
                    emitter.complete();
                });
        emitter.onError(ignored -> disconnect.run());
        QueryEventSubscription current =
                orchestrationService.subscribe(
                        queryId,
                        subject,
                        afterSequence,
                        event -> send(emitter, event, terminalSent, queryId, subject));
        subscription.set(current);
        if (terminalSent.get()) {
            current.close();
            subscription.compareAndSet(current, null);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(emitter);
    }

    @GetMapping(path = "/{queryId}/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(
            @PathVariable @Pattern(regexp = QUERY_ID_PATTERN) String queryId) {
        QueryExport export =
                orchestrationService.export(
                        queryId,
                        subjectContextAccessor.requireCurrent(),
                        requestContextAccessor.requireCurrent());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + export.fileName() + "\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(export.content().getBytes(StandardCharsets.UTF_8));
    }

    private void send(
            SseEmitter emitter,
            QueryStreamEvent event,
            AtomicBoolean terminalSent,
            String queryId,
            SubjectContext subject) {
        try {
            emitter.send(
                    SseEmitter.event()
                            .id(Long.toString(event.sequence()))
                            .name("query")
                            .data(event, MediaType.APPLICATION_JSON));
            if (event.eventType() == QueryStreamEvent.EventType.TERMINAL) {
                terminalSent.set(true);
                emitter.complete();
            }
        } catch (IOException | IllegalStateException exception) {
            orchestrationService.cancelOnDisconnect(queryId, subject);
            emitter.completeWithError(exception);
            throw new QueryEventDeliveryException(exception);
        }
    }

    private static long parseLastEventId(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            long parsed = Long.parseLong(value);
            if (parsed < 0) {
                throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
    }

    private static final class QueryEventDeliveryException extends RuntimeException {
        QueryEventDeliveryException(Throwable cause) {
            super("SSE event delivery failed", cause);
        }
    }
}
