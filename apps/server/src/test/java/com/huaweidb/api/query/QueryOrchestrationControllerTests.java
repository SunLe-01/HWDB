package com.huaweidb.api.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.config.QueryOrchestrationProperties;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.QuerySession;
import com.huaweidb.contracts.v1.QueryStreamEvent;
import com.huaweidb.contracts.v1.QuerySubmissionRequest;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.orchestration.QueryEventSubscription;
import com.huaweidb.orchestration.QueryExport;
import com.huaweidb.orchestration.QueryOrchestrationException;
import com.huaweidb.orchestration.QueryOrchestrationService;
import com.huaweidb.requestcontext.RequestContextAccessor;
import io.opentelemetry.context.Scope;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class QueryOrchestrationControllerTests {

    private static final Instant NOW = Instant.parse("2026-07-28T12:00:00Z");

    private QueryOrchestrationService orchestrationService;
    private SubjectContextAccessor subjectContextAccessor;
    private RequestContextAccessor requestContextAccessor;
    private QueryOrchestrationController controller;
    private SubjectContext subject;
    private RequestContext requestContext;

    @BeforeEach
    void setUp() {
        orchestrationService = mock(QueryOrchestrationService.class);
        subjectContextAccessor = mock(SubjectContextAccessor.class);
        requestContextAccessor = new RequestContextAccessor();
        subject = subject();
        requestContext = requestContext();
        when(subjectContextAccessor.requireCurrent()).thenReturn(subject);
        controller =
                new QueryOrchestrationController(
                        orchestrationService,
                        subjectContextAccessor,
                        requestContextAccessor,
                        new QueryOrchestrationProperties(2, 8, 100, 32, 3, Duration.ofMinutes(1)));
    }

    @Test
    void submitsWithTrustedContextsAndReturnsAcceptedNoStoreResponse() {
        QuerySubmissionRequest request =
                new QuerySubmissionRequest(
                        ContractVersions.V1,
                        "idem-query-001",
                        null,
                        "retail-v1",
                        "sales by region");
        QuerySession session = session(QuerySession.State.SUBMITTED, 1);
        when(orchestrationService.submit(request, subject, requestContext)).thenReturn(session);

        try (Scope ignored = requestContextAccessor.bind(requestContext)) {
            ResponseEntity<QuerySession> response = controller.submit(request);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(response.getBody()).isSameAs(session);
        }

        verify(orchestrationService).submit(request, subject, requestContext);
    }

    @Test
    void replaysEventsAfterLastEventIdAndClosesAnImmediateTerminalSubscription() {
        QueryEventSubscription subscription = mock(QueryEventSubscription.class);
        QueryStreamEvent event =
                new QueryStreamEvent(
                        ContractVersions.V1,
                        "query-1",
                        18,
                        QueryStreamEvent.EventType.TERMINAL,
                        QuerySession.State.COMPLETED,
                        NOW,
                        session(QuerySession.State.COMPLETED, 18));
        when(orchestrationService.subscribe(
                        eq("query-1"),
                        same(subject),
                        eq(17L),
                        org.mockito.ArgumentMatchers.<Consumer<QueryStreamEvent>>any()))
                .thenAnswer(
                        invocation -> {
                            Consumer<QueryStreamEvent> consumer = invocation.getArgument(3);
                            consumer.accept(event);
                            return subscription;
                        });

        ResponseEntity<SseEmitter> response = controller.events("query-1", "17");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getBody()).isNotNull();
        verify(subscription).close();
    }

    @Test
    void rejectsMalformedLastEventIdBeforeOpeningSubscription() {
        assertThatThrownBy(() -> controller.events("query-1", "not-a-sequence"))
                .isInstanceOf(QueryOrchestrationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REQUEST_VALIDATION_FAILED);
    }

    @Test
    void exportsOnlyTheServerAuthorizedArtifact() {
        when(orchestrationService.export("query-1", subject, requestContext))
                .thenReturn(new QueryExport("huaweidb-query-1.csv", "\"Region\"\n\"East\"\n"));

        try (Scope ignored = requestContextAccessor.bind(requestContext)) {
            ResponseEntity<byte[]> response = controller.export("query-1");

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                    .isEqualTo("attachment; filename=\"huaweidb-query-1.csv\"");
            assertThat(response.getBody()).asString().contains("East");
        }

        verify(orchestrationService).export("query-1", subject, requestContext);
    }

    private static QuerySession session(QuerySession.State state, long sequence) {
        return new QuerySession(
                ContractVersions.V1,
                "query-1",
                "conversation-1",
                "retail-v1",
                "sales by region",
                state,
                sequence,
                NOW,
                NOW,
                null,
                null,
                null,
                null);
    }

    private static SubjectContext subject() {
        return new SubjectContext(
                ContractVersions.V1,
                "subject-1",
                SubjectContext.SubjectType.USER,
                "organization-1",
                List.of("ANALYST"),
                List.of(),
                1L);
    }

    private static RequestContext requestContext() {
        return new RequestContext(
                ContractVersions.V1,
                "request-1",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                NOW,
                "session-1");
    }
}
