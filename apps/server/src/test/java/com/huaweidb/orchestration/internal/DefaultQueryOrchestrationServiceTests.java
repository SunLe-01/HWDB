package com.huaweidb.orchestration.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.QueryOrchestrationProperties;
import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ClarificationRequest;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryClarificationAnswer;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.contracts.v1.QuerySession;
import com.huaweidb.contracts.v1.QueryStreamEvent;
import com.huaweidb.contracts.v1.QuerySubmissionRequest;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.model.ModelGatewayException;
import com.huaweidb.model.QueryIrGenerationService;
import com.huaweidb.orchestration.QueryOrchestrationException;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.QueryCompiler;
import com.huaweidb.querycompiler.QueryPlan;
import com.huaweidb.queryexecution.QueryExecutionException;
import com.huaweidb.queryexecution.QueryExecutionGateway;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.sqlpolicy.SqlPolicyEnforcer;
import com.huaweidb.testing.QuerySecurityFixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.support.TaskExecutorAdapter;

class DefaultQueryOrchestrationServiceTests {

    private static final Instant NOW = Instant.parse("2026-07-28T12:00:00Z");

    private QueryIrGenerationService generationService;
    private SemanticCatalogService catalogService;
    private QueryCompiler queryCompiler;
    private SqlPolicyEnforcer sqlPolicyEnforcer;
    private QueryExecutionGateway executionGateway;
    private PolicyDecisionPoint policyDecisionPoint;
    private AuditRecorder auditRecorder;
    private SubjectContext subject;
    private RequestContext requestContext;
    private QueryCompilation compilation;
    private ApprovedSql approvedSql;
    private ApprovedQueryResult approvedResult;

    @BeforeEach
    void setUp() {
        generationService = mock(QueryIrGenerationService.class);
        catalogService = mock(SemanticCatalogService.class);
        queryCompiler = mock(QueryCompiler.class);
        sqlPolicyEnforcer = mock(SqlPolicyEnforcer.class);
        executionGateway = mock(QueryExecutionGateway.class);
        policyDecisionPoint = mock(PolicyDecisionPoint.class);
        auditRecorder = mock(AuditRecorder.class);
        subject = subject("subject-1");
        requestContext = requestContext("request-1");

        AuthorizedSemanticCatalog catalog = QuerySecurityFixtures.authorizedCatalog();
        QueryPlan plan = mock(QueryPlan.class);
        when(plan.domainId()).thenReturn("retail");
        when(plan.policyVersion()).thenReturn("local-v3");
        when(plan.metrics()).thenReturn(List.of());
        when(plan.dimensions()).thenReturn(List.of());
        when(plan.timeWindow())
                .thenReturn(
                        new QueryPlan.TimeWindow(
                                "dimension:order_date",
                                "field:orders.ordered_at",
                                LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 2, 1),
                                "Asia/Shanghai",
                                com.huaweidb.contracts.v1.QueryIr.TimeGranularity.MONTH));
        CompiledQuery compiled = mock(CompiledQuery.class);
        compilation = new QueryCompilation(plan, compiled);
        approvedSql =
                new ApprovedSql(
                        "SELECT 1",
                        "b".repeat(64),
                        List.of(),
                        List.of("analytics.orders"),
                        List.of("analytics.orders.amount"),
                        List.of("SUM"),
                        List.of("dimension:region"),
                        List.of("ROW_FILTER"),
                        100,
                        1000);
        approvedResult = result("query-result");

        when(catalogService.loadAuthorizedCatalog("retail-v1", subject, requestContext))
                .thenReturn(catalog);
        when(queryCompiler.compile(any(), eq(catalog))).thenReturn(compilation);
        when(sqlPolicyEnforcer.approve(
                        plan, compiled, requestContext.requestId(), subject.subjectId()))
                .thenReturn(approvedSql);
        when(executionGateway.execute(compiled, approvedSql, subject, requestContext))
                .thenReturn(approvedResult);
    }

    @Test
    void completesInFixedOrderAndDeduplicatesIdenticalSubmission() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(validValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySubmissionRequest request = submission("idem-query-001", "sales by region");

        QuerySession first = service.submit(request, subject, requestContext);
        QuerySession duplicate = service.submit(request, subject, requestContext);
        List<QueryStreamEvent> events = new ArrayList<>();
        service.subscribe(first.queryId(), subject, 0, events::add);

        assertThat(first.state()).isEqualTo(QuerySession.State.COMPLETED);
        assertThat(duplicate.queryId()).isEqualTo(first.queryId());
        assertThat(events)
                .extracting(QueryStreamEvent::state)
                .containsExactly(
                        QuerySession.State.SUBMITTED,
                        QuerySession.State.GENERATING_IR,
                        QuerySession.State.COMPILING,
                        QuerySession.State.APPLYING_POLICY,
                        QuerySession.State.EXECUTING,
                        QuerySession.State.COMPLETED);
        assertThat(events)
                .extracting(QueryStreamEvent::sequence)
                .containsExactly(1L, 2L, 3L, 4L, 5L, 6L);
        verify(generationService).generate(any(), eq(subject), eq(requestContext));
    }

    @Test
    void rejectsReusingIdempotencyKeyForDifferentQuestion() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(validValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        service.submit(submission("idem-query-002", "sales"), subject, requestContext);

        assertThatThrownBy(
                        () ->
                                service.submit(
                                        submission("idem-query-002", "profit"),
                                        subject,
                                        requestContext))
                .isInstanceOf(QueryOrchestrationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);
    }

    @Test
    void resumesOnlyAfterAnsweringEveryServerIssuedClarification() {
        QueryValidationResult clarification = clarificationValidation();
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(clarification), generation(validValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySession waiting =
                service.submit(submission("idem-query-003", "sales"), subject, requestContext);

        QuerySession completed =
                service.clarify(
                        waiting.queryId(),
                        new QueryClarificationAnswer(
                                ContractVersions.V1,
                                "idem-answer-003",
                                List.of(
                                        new QueryClarificationAnswer.Answer(
                                                "clarify-time", "2026-01-01 to 2026-01-31"))),
                        subject,
                        requestContext);

        assertThat(waiting.state()).isEqualTo(QuerySession.State.CLARIFICATION_REQUIRED);
        assertThat(completed.state()).isEqualTo(QuerySession.State.COMPLETED);
        verify(generationService, org.mockito.Mockito.times(2))
                .generate(any(), eq(subject), eq(requestContext));
    }

    @Test
    void retainsAnswersAcrossMultipleClarificationRounds() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(
                        generation(
                                clarificationValidation(
                                        "clarify-time",
                                        ClarificationRequest.ClarificationType.MISSING_TIME_RANGE)),
                        generation(
                                clarificationValidation(
                                        "clarify-metric",
                                        ClarificationRequest.ClarificationType.METRIC_AMBIGUITY)),
                        generation(validValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySession first =
                service.submit(submission("idem-query-multi", "sales"), subject, requestContext);

        QuerySession second =
                service.clarify(
                        first.queryId(),
                        clarification("idem-answer-time", "clarify-time", "2026 Q1"),
                        subject,
                        requestContext);
        QuerySession completed =
                service.clarify(
                        second.queryId(),
                        clarification("idem-answer-metric", "clarify-metric", "gross sales"),
                        subject,
                        requestContext);

        ArgumentCaptor<NaturalLanguageQueryRequest> requests =
                ArgumentCaptor.forClass(NaturalLanguageQueryRequest.class);
        verify(generationService, org.mockito.Mockito.times(3))
                .generate(requests.capture(), eq(subject), eq(requestContext));
        assertThat(completed.state()).isEqualTo(QuerySession.State.COMPLETED);
        assertThat(requests.getAllValues().getLast().question())
                .contains("clarify-time: 2026 Q1", "clarify-metric: gross sales");
    }

    @Test
    void leavesSessionWaitingWhenClarificationWouldExceedQuestionLimit() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(clarificationValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySession waiting =
                service.submit(
                        submission("idem-query-length", "q".repeat(1900)), subject, requestContext);

        assertThatThrownBy(
                        () ->
                                service.clarify(
                                        waiting.queryId(),
                                        clarification(
                                                "idem-answer-length",
                                                "clarify-time",
                                                "v".repeat(200)),
                                        subject,
                                        requestContext))
                .isInstanceOf(QueryOrchestrationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REQUEST_VALIDATION_FAILED);
        assertThat(service.get(waiting.queryId(), subject).state())
                .isEqualTo(QuerySession.State.CLARIFICATION_REQUIRED);
        verify(generationService).generate(any(), eq(subject), eq(requestContext));
    }

    @Test
    void mapsModelFailureToRetryableFailedStateWithoutExecution() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenThrow(new ModelGatewayException(null));
        DefaultQueryOrchestrationService service = service(syncExecutor());

        QuerySession failed =
                service.submit(submission("idem-query-004", "sales"), subject, requestContext);

        assertThat(failed.state()).isEqualTo(QuerySession.State.FAILED);
        assertThat(failed.failure().errorCode()).isEqualTo(ErrorCode.MODEL_ERROR);
        assertThat(failed.failure().retryable()).isTrue();
        verify(executionGateway, never()).execute(any(), any(), any(), any());
    }

    @Test
    void propagatesCancellationForExecutingQuery() throws Exception {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(validValidation()));
        CountDownLatch executionStarted = new CountDownLatch(1);
        CountDownLatch releaseExecution = new CountDownLatch(1);
        when(executionGateway.execute(any(), any(), eq(subject), eq(requestContext)))
                .thenAnswer(
                        ignored -> {
                            executionStarted.countDown();
                            try {
                                releaseExecution.await();
                                return approvedResult;
                            } catch (InterruptedException exception) {
                                Thread.currentThread().interrupt();
                                throw new QueryExecutionException(
                                        ErrorCode.QUERY_CANCELLED, exception);
                            }
                        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            DefaultQueryOrchestrationService service = service(new TaskExecutorAdapter(executor));
            QuerySession running =
                    service.submit(submission("idem-query-005", "sales"), subject, requestContext);
            assertThat(executionStarted.await(5, TimeUnit.SECONDS)).isTrue();

            QuerySession cancelled = service.cancel(running.queryId(), subject);

            assertThat(cancelled.state()).isEqualTo(QuerySession.State.CANCELLED);
            verify(executionGateway)
                    .cancel(running.queryId(), requestContext.requestId(), requestContext);
        } finally {
            releaseExecution.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void reauthorizesExportAndNeutralizesSpreadsheetFormulaCells() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(validValidation()));
        when(policyDecisionPoint.evaluate(eq(subject), any(), eq(requestContext)))
                .thenReturn(exportDecision());
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySession completed =
                service.submit(submission("idem-query-006", "sales"), subject, requestContext);

        var export = service.export(completed.queryId(), subject, requestContext);

        assertThat(export.content()).contains("\"'=SUM(A1:A2)\"");
        verify(policyDecisionPoint).evaluate(eq(subject), any(), eq(requestContext));
        ArgumentCaptor<AuditRecord> audits = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.atLeastOnce()).record(audits.capture());
        assertThat(audits.getAllValues())
                .anySatisfy(
                        audit -> {
                            assertThat(audit.eventType()).isEqualTo(AuditEvent.EventType.EXPORT);
                            assertThat(audit.resourceId()).isEqualTo(completed.queryId());
                        });
    }

    @Test
    void hidesAnotherSubjectsSessionAsNotFound() {
        when(generationService.generate(any(), eq(subject), eq(requestContext)))
                .thenReturn(generation(validValidation()));
        DefaultQueryOrchestrationService service = service(syncExecutor());
        QuerySession completed =
                service.submit(submission("idem-query-007", "sales"), subject, requestContext);

        assertThatThrownBy(() -> service.get(completed.queryId(), subject("subject-2")))
                .isInstanceOf(QueryOrchestrationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    private DefaultQueryOrchestrationService service(
            org.springframework.core.task.AsyncTaskExecutor executor) {
        return new DefaultQueryOrchestrationService(
                generationService,
                catalogService,
                queryCompiler,
                sqlPolicyEnforcer,
                executionGateway,
                policyDecisionPoint,
                auditRecorder,
                new RequestContextAccessor(),
                new QueryOrchestrationProperties(2, 8, 100, 32, 3, Duration.ofMinutes(1)),
                executor,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static org.springframework.core.task.AsyncTaskExecutor syncExecutor() {
        return new TaskExecutorAdapter(Runnable::run);
    }

    private static QuerySubmissionRequest submission(String idempotencyKey, String question) {
        return new QuerySubmissionRequest(
                ContractVersions.V1, idempotencyKey, null, "retail-v1", question);
    }

    private static QueryIrGenerationResult generation(QueryValidationResult validation) {
        return new QueryIrGenerationResult(
                ContractVersions.V1,
                "query-1",
                "stub",
                "stub-model",
                "query-ir-v1",
                "c".repeat(64),
                NOW,
                validation,
                new QueryIrGenerationResult.ModelUsage(1, 1, 2));
    }

    private static QueryValidationResult validValidation() {
        return QuerySecurityFixtures.validQuery();
    }

    private static QueryValidationResult clarificationValidation() {
        return clarificationValidation(
                "clarify-time", ClarificationRequest.ClarificationType.MISSING_TIME_RANGE);
    }

    private static QueryValidationResult clarificationValidation(
            String clarificationId, ClarificationRequest.ClarificationType type) {
        ClarificationRequest clarification =
                new ClarificationRequest(
                        ContractVersions.V1,
                        "query-1",
                        List.of(type.name()),
                        List.of(
                                new ClarificationRequest.ClarificationQuestion(
                                        clarificationId, type, List.of())));
        return new QueryValidationResult(
                ContractVersions.V1,
                QueryValidationResult.Status.CLARIFICATION_REQUIRED,
                null,
                null,
                clarification,
                List.of("MISSING_TIME_RANGE"),
                "retail-v1",
                "local-v3");
    }

    private static QueryClarificationAnswer clarification(
            String idempotencyKey, String questionId, String value) {
        return new QueryClarificationAnswer(
                ContractVersions.V1,
                idempotencyKey,
                List.of(new QueryClarificationAnswer.Answer(questionId, value)));
    }

    private static SubjectContext subject(String id) {
        return new SubjectContext(
                ContractVersions.V1,
                id,
                SubjectContext.SubjectType.USER,
                "org-1",
                List.of("SALES_ANALYST"),
                List.of(new SubjectContext.SubjectAttribute("region", "EAST")),
                1L);
    }

    private static RequestContext requestContext(String requestId) {
        return new RequestContext(
                ContractVersions.V1,
                requestId,
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                NOW,
                "session-1");
    }

    private static ApprovedQueryResult result(String queryId) {
        QueryResult queryResult =
                new QueryResult(
                        ContractVersions.V1,
                        queryId,
                        NOW,
                        QueryResult.Presentation.TABLE,
                        "Sales result",
                        List.of(
                                new QueryResult.ResultColumn(
                                        "metric:sales",
                                        "Sales",
                                        QueryResult.DataType.DECIMAL,
                                        false)),
                        List.of(
                                new QueryResult.ResultRow(
                                        List.of(
                                                new QueryResult.ResultCell(
                                                        "metric:sales", "=SUM(A1:A2)")))));
        return new ApprovedQueryResult(
                ContractVersions.V1,
                "request-1",
                queryId,
                NOW,
                queryResult,
                new ApprovedQueryResult.ExecutionSummary("test-mysql", 1, 5, 1L, false),
                false);
    }

    private static PolicyDecision exportDecision() {
        return new PolicyDecision(
                ContractVersions.V1,
                "decision-export",
                PolicyDecision.Effect.ALLOW,
                "subject-1",
                "local-v3",
                List.of("ALLOW"),
                List.of(),
                new PolicyDecision.DataConstraints(
                        List.of("retail"),
                        List.of(),
                        List.of(),
                        List.of(),
                        100L,
                        1000L,
                        true,
                        false));
    }
}
