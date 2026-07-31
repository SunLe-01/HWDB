package com.huaweidb.orchestration.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.QueryOrchestrationProperties;
import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryClarificationAnswer;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.contracts.v1.QuerySession;
import com.huaweidb.contracts.v1.QuerySessionList;
import com.huaweidb.contracts.v1.QueryStreamEvent;
import com.huaweidb.contracts.v1.QuerySubmissionRequest;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.model.ModelGatewayException;
import com.huaweidb.model.QueryIrGenerationService;
import com.huaweidb.orchestration.QueryEventSubscription;
import com.huaweidb.orchestration.QueryExport;
import com.huaweidb.orchestration.QueryOrchestrationException;
import com.huaweidb.orchestration.QueryOrchestrationService;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.QueryCompilationException;
import com.huaweidb.querycompiler.QueryCompiler;
import com.huaweidb.querycompiler.QueryPlan;
import com.huaweidb.queryexecution.QueryExecutionException;
import com.huaweidb.queryexecution.QueryExecutionGateway;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import com.huaweidb.semantic.SemanticCatalogUnavailableException;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.sqlpolicy.SqlPolicyEnforcer;
import com.huaweidb.sqlpolicy.SqlPolicyException;
import io.opentelemetry.context.Scope;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;

@Service
class DefaultQueryOrchestrationService implements QueryOrchestrationService {

    private static final int MAXIMUM_HISTORY_RESULTS = 100;
    private static final int MAXIMUM_QUESTION_LENGTH = 2000;

    private final QueryIrGenerationService generationService;
    private final SemanticCatalogService catalogService;
    private final QueryCompiler queryCompiler;
    private final SqlPolicyEnforcer sqlPolicyEnforcer;
    private final QueryExecutionGateway executionGateway;
    private final PolicyDecisionPoint policyDecisionPoint;
    private final AuditRecorder auditRecorder;
    private final RequestContextAccessor requestContextAccessor;
    private final QueryOrchestrationProperties properties;
    private final AsyncTaskExecutor taskExecutor;
    private final Clock clock;
    private final Map<String, SessionRecord> sessions = new ConcurrentHashMap<>();
    private final Map<IdempotencyKey, IdempotencyBinding> idempotency = new ConcurrentHashMap<>();

    @Autowired
    DefaultQueryOrchestrationService(
            QueryIrGenerationService generationService,
            SemanticCatalogService catalogService,
            QueryCompiler queryCompiler,
            SqlPolicyEnforcer sqlPolicyEnforcer,
            QueryExecutionGateway executionGateway,
            PolicyDecisionPoint policyDecisionPoint,
            AuditRecorder auditRecorder,
            RequestContextAccessor requestContextAccessor,
            QueryOrchestrationProperties properties,
            @Qualifier("queryOrchestrationExecutor") AsyncTaskExecutor taskExecutor) {
        this(
                generationService,
                catalogService,
                queryCompiler,
                sqlPolicyEnforcer,
                executionGateway,
                policyDecisionPoint,
                auditRecorder,
                requestContextAccessor,
                properties,
                taskExecutor,
                Clock.systemUTC());
    }

    DefaultQueryOrchestrationService(
            QueryIrGenerationService generationService,
            SemanticCatalogService catalogService,
            QueryCompiler queryCompiler,
            SqlPolicyEnforcer sqlPolicyEnforcer,
            QueryExecutionGateway executionGateway,
            PolicyDecisionPoint policyDecisionPoint,
            AuditRecorder auditRecorder,
            RequestContextAccessor requestContextAccessor,
            QueryOrchestrationProperties properties,
            AsyncTaskExecutor taskExecutor,
            Clock clock) {
        this.generationService = generationService;
        this.catalogService = catalogService;
        this.queryCompiler = queryCompiler;
        this.sqlPolicyEnforcer = sqlPolicyEnforcer;
        this.executionGateway = executionGateway;
        this.policyDecisionPoint = policyDecisionPoint;
        this.auditRecorder = auditRecorder;
        this.requestContextAccessor = requestContextAccessor;
        this.properties = properties;
        this.taskExecutor = taskExecutor;
        this.clock = clock;
    }

    @Override
    public synchronized QuerySession submit(
            QuerySubmissionRequest request, SubjectContext subject, RequestContext requestContext) {
        String fingerprint = submissionFingerprint(request);
        IdempotencyKey key = new IdempotencyKey(subject.subjectId(), request.idempotencyKey());
        IdempotencyBinding existing = idempotency.get(key);
        if (existing != null) {
            if (!existing.fingerprint().equals(fingerprint)) {
                throw new QueryOrchestrationException(ErrorCode.IDEMPOTENCY_CONFLICT);
            }
            return requireOwned(existing.queryId(), subject).snapshot();
        }
        evictCompletedSessions();
        if (sessions.size() >= properties.sessionCapacity()) {
            throw new QueryOrchestrationException(ErrorCode.QUERY_RATE_LIMITED);
        }
        String queryId = "qry-" + UUID.randomUUID();
        String conversationId =
                request.conversationId() == null
                        ? "conv-" + UUID.randomUUID()
                        : request.conversationId();
        SessionRecord session =
                new SessionRecord(
                        queryId,
                        conversationId,
                        subject,
                        request.semanticModelVersion(),
                        request.question(),
                        requestContext,
                        Instant.now(clock),
                        properties.eventHistoryCapacity(),
                        clock);
        sessions.put(queryId, session);
        idempotency.put(key, new IdempotencyBinding(fingerprint, queryId));
        try {
            auditState(
                    session,
                    QuerySession.State.SUBMITTED,
                    AuditEvent.Outcome.SUCCESS,
                    "ACCEPTED",
                    0,
                    null);
        } catch (RuntimeException exception) {
            remove(session);
            throw exception;
        }
        schedule(session);
        return session.snapshot();
    }

    @Override
    public synchronized QuerySession clarify(
            String queryId,
            QueryClarificationAnswer answer,
            SubjectContext subject,
            RequestContext requestContext) {
        SessionRecord session = requireOwned(queryId, subject);
        String fingerprint = clarificationFingerprint(answer);
        String existing = session.clarificationFingerprint(answer.idempotencyKey());
        if (existing != null) {
            if (!existing.equals(fingerprint)) {
                throw new QueryOrchestrationException(ErrorCode.IDEMPOTENCY_CONFLICT);
            }
            return session.snapshot();
        }
        session.acceptClarification(
                answer, fingerprint, requestContext, properties.maximumClarificationAttempts());
        auditState(
                session,
                QuerySession.State.SUBMITTED,
                AuditEvent.Outcome.SUCCESS,
                "CLARIFICATION_ACCEPTED",
                0,
                null);
        schedule(session);
        return session.snapshot();
    }

    @Override
    public QuerySession get(String queryId, SubjectContext subject) {
        SessionRecord session = requireOwned(queryId, subject);
        QuerySession snapshot = session.snapshot();
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.RESULT_ACCESS,
                        subject.subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "query_result",
                        queryId,
                        List.of(new AuditEvent.AuditAttribute("state", snapshot.state().name()))));
        return snapshot;
    }

    @Override
    public QuerySessionList list(SubjectContext subject) {
        List<QuerySession> visible =
                sessions.values().stream()
                        .filter(session -> session.ownerId().equals(subject.subjectId()))
                        .map(SessionRecord::snapshot)
                        .sorted(Comparator.comparing(QuerySession::updatedAt).reversed())
                        .limit(MAXIMUM_HISTORY_RESULTS)
                        .toList();
        return new QuerySessionList(ContractVersions.V1, visible);
    }

    @Override
    public QuerySession cancel(String queryId, SubjectContext subject) {
        SessionRecord session = requireOwned(queryId, subject);
        cancel(session);
        return session.snapshot();
    }

    @Override
    public void cancelOnDisconnect(String queryId, SubjectContext subject) {
        SessionRecord session = requireOwned(queryId, subject);
        if (!session.isTerminal()) {
            cancel(session);
        }
    }

    @Override
    public QueryEventSubscription subscribe(
            String queryId,
            SubjectContext subject,
            long afterSequence,
            Consumer<QueryStreamEvent> consumer) {
        if (afterSequence < 0) {
            throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
        return requireOwned(queryId, subject).subscribe(afterSequence, consumer);
    }

    @Override
    public QueryExport export(
            String queryId, SubjectContext subject, RequestContext requestContext) {
        SessionRecord session = requireOwned(queryId, subject);
        ExportSnapshot export = session.exportSnapshot();
        PolicyDecision decision =
                policyDecisionPoint.evaluate(
                        subject,
                        new PolicyTarget(
                                PolicyAction.EXPORT,
                                new ResourceName("domain:" + export.domainId())),
                        requestContext);
        if (decision.effect() != PolicyDecision.Effect.ALLOW
                || decision.dataConstraints() == null
                || !decision.dataConstraints().exportAllowed()) {
            throw new QueryOrchestrationException(ErrorCode.AUTHORIZATION_DENIED);
        }
        String csv = toCsv(export.result().result());
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.EXPORT,
                        subject.subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "query_result",
                        queryId,
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "row_count",
                                        Long.toString(export.result().summary().rowCount())),
                                new AuditEvent.AuditAttribute(
                                        "masked_column_count",
                                        Integer.toString(export.maskedOutputIds().size())))));
        return new QueryExport("huaweidb-" + queryId + ".csv", csv);
    }

    private void schedule(SessionRecord session) {
        try {
            Future<?> future = taskExecutor.submit(() -> run(session));
            session.attachFuture(future);
        } catch (RejectedExecutionException exception) {
            session.fail(ErrorCode.QUERY_RATE_LIMITED, "ORCHESTRATION_QUEUE_FULL", true);
            auditState(
                    session,
                    QuerySession.State.FAILED,
                    AuditEvent.Outcome.FAILED,
                    "ORCHESTRATION_QUEUE_FULL",
                    0,
                    null);
        }
    }

    private void run(SessionRecord session) {
        RequestContext requestContext = session.requestContext();
        try (Scope ignored = requestContextAccessor.bind(requestContext)) {
            long stageStarted = System.nanoTime();
            if (!session.begin(QuerySession.State.GENERATING_IR)) {
                return;
            }
            NaturalLanguageQueryRequest request =
                    new NaturalLanguageQueryRequest(
                            ContractVersions.V1,
                            session.queryId(),
                            session.semanticModelVersion(),
                            session.workingQuestion());
            QueryIrGenerationResult generated =
                    generationService.generate(request, session.subject(), requestContext);
            QueryValidationResult validation = generated.validation();
            if (validation.status() == QueryValidationResult.Status.CLARIFICATION_REQUIRED) {
                session.clarificationRequired(validation);
                auditState(
                        session,
                        QuerySession.State.CLARIFICATION_REQUIRED,
                        AuditEvent.Outcome.FAILED,
                        "CLARIFICATION_REQUIRED",
                        elapsedMillis(stageStarted),
                        null);
                return;
            }
            if (validation.status() == QueryValidationResult.Status.REJECTED) {
                session.reject(validation);
                auditState(
                        session,
                        QuerySession.State.REJECTED,
                        AuditEvent.Outcome.DENIED,
                        "QUERY_IR_REJECTED",
                        elapsedMillis(stageStarted),
                        null);
                return;
            }
            auditState(
                    session,
                    QuerySession.State.GENERATING_IR,
                    AuditEvent.Outcome.SUCCESS,
                    "COMPLETED",
                    elapsedMillis(stageStarted),
                    null);
            if (!session.beginCompilation(validation)) {
                return;
            }
            stageStarted = System.nanoTime();
            AuthorizedSemanticCatalog catalog =
                    catalogService.loadAuthorizedCatalog(
                            session.semanticModelVersion(), session.subject(), requestContext);
            QueryCompilation compilation = queryCompiler.compile(validation, catalog);
            auditState(
                    session,
                    QuerySession.State.COMPILING,
                    AuditEvent.Outcome.SUCCESS,
                    "COMPLETED",
                    elapsedMillis(stageStarted),
                    null);
            if (!session.begin(QuerySession.State.APPLYING_POLICY)) {
                return;
            }
            stageStarted = System.nanoTime();
            ApprovedSql approved =
                    sqlPolicyEnforcer.approve(
                            compilation.plan(),
                            compilation.compiledQuery(),
                            requestContext.requestId(),
                            session.ownerId());
            auditState(
                    session,
                    QuerySession.State.APPLYING_POLICY,
                    AuditEvent.Outcome.SUCCESS,
                    "COMPLETED",
                    elapsedMillis(stageStarted),
                    null);
            if (!session.begin(QuerySession.State.EXECUTING)) {
                return;
            }
            stageStarted = System.nanoTime();
            ApprovedQueryResult result =
                    executionGateway.execute(
                            compilation.compiledQuery(),
                            approved,
                            session.subject(),
                            requestContext);
            session.complete(
                    result,
                    metadata(
                            compilation.plan(),
                            approved,
                            result,
                            catalog.dataConstraints().exportAllowed()),
                    compilation.plan().domainId(),
                    approved.maskedOutputIds());
            auditState(
                    session,
                    QuerySession.State.COMPLETED,
                    AuditEvent.Outcome.SUCCESS,
                    "COMPLETED",
                    elapsedMillis(stageStarted),
                    result.summary().rowCount());
        } catch (ModelGatewayException exception) {
            fail(session, ErrorCode.MODEL_ERROR, "MODEL_GENERATION_FAILED", true);
        } catch (SemanticCatalogUnavailableException exception) {
            fail(session, ErrorCode.RESOURCE_NOT_FOUND, "SEMANTIC_CATALOG_UNAVAILABLE", false);
        } catch (QueryCompilationException exception) {
            fail(session, ErrorCode.QUERY_IR_INVALID, exception.reason().name(), false);
        } catch (SqlPolicyException exception) {
            fail(session, ErrorCode.SQL_POLICY_REJECTED, exception.reason().name(), false);
        } catch (QueryExecutionException exception) {
            fail(
                    session,
                    exception.errorCode(),
                    "QUERY_EXECUTION_FAILED",
                    retryable(exception.errorCode()));
        } catch (RuntimeException exception) {
            fail(session, ErrorCode.INTERNAL_ERROR, "ORCHESTRATION_FAILED", true);
        }
    }

    private void cancel(SessionRecord session) {
        Cancellation cancellation = session.requestCancellation();
        if (!cancellation.accepted()) {
            return;
        }
        if (cancellation.future() != null) {
            cancellation.future().cancel(true);
        }
        if (cancellation.propagateToProxy()) {
            try {
                executionGateway.cancel(
                        session.queryId(),
                        cancellation.requestContext().requestId(),
                        cancellation.requestContext());
            } catch (QueryExecutionException exception) {
                session.failCancellation(exception.errorCode(), "CANCEL_PROPAGATION_FAILED", true);
                return;
            }
        }
        session.cancelled();
        auditState(
                session,
                QuerySession.State.CANCELLED,
                AuditEvent.Outcome.SUCCESS,
                "CANCELLED_BY_CALLER",
                0,
                null);
    }

    private void fail(
            SessionRecord session, ErrorCode errorCode, String reasonCode, boolean retryable) {
        session.fail(errorCode, reasonCode, retryable);
        auditState(
                session, QuerySession.State.FAILED, AuditEvent.Outcome.FAILED, reasonCode, 0, null);
    }

    private void auditState(
            SessionRecord session,
            QuerySession.State state,
            AuditEvent.Outcome outcome,
            String reasonCode,
            long durationMs,
            Long rowCount) {
        List<AuditEvent.AuditAttribute> attributes = new ArrayList<>();
        attributes.add(new AuditEvent.AuditAttribute("state", state.name()));
        attributes.add(new AuditEvent.AuditAttribute("reason_code", reasonCode));
        attributes.add(new AuditEvent.AuditAttribute("duration_ms", Long.toString(durationMs)));
        if (rowCount != null) {
            attributes.add(new AuditEvent.AuditAttribute("row_count", Long.toString(rowCount)));
        }
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.QUERY_ORCHESTRATION,
                        session.ownerId(),
                        outcome,
                        "query",
                        session.queryId(),
                        attributes));
    }

    private static long elapsedMillis(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private synchronized void evictCompletedSessions() {
        int required = sessions.size() - properties.sessionCapacity() + 1;
        if (required <= 0) {
            return;
        }
        sessions.values().stream()
                .filter(SessionRecord::isTerminal)
                .sorted(Comparator.comparing(SessionRecord::updatedAt))
                .limit(required)
                .toList()
                .forEach(this::remove);
    }

    private void remove(SessionRecord session) {
        sessions.remove(session.queryId(), session);
        idempotency
                .entrySet()
                .removeIf(entry -> entry.getValue().queryId().equals(session.queryId()));
    }

    private SessionRecord requireOwned(String queryId, SubjectContext subject) {
        SessionRecord session = sessions.get(queryId);
        if (session == null || !session.ownerId().equals(subject.subjectId())) {
            throw new QueryOrchestrationException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return session;
    }

    private static QuerySession.ResultMetadata metadata(
            QueryPlan plan,
            ApprovedSql approved,
            ApprovedQueryResult result,
            boolean exportAllowed) {
        List<String> metrics =
                plan.metrics().stream()
                        .filter(QueryPlan.Metric::selected)
                        .map(QueryPlan.Metric::metricId)
                        .toList();
        List<String> dimensions =
                plan.dimensions().stream()
                        .filter(QueryPlan.Dimension::selected)
                        .map(QueryPlan.Dimension::dimensionId)
                        .toList();
        return new QuerySession.ResultMetadata(
                metrics,
                dimensions,
                plan.timeWindow().startInclusive(),
                plan.timeWindow().endExclusive().minusDays(1),
                plan.policyVersion(),
                approved.maskedOutputIds(),
                exportAllowed,
                result.generatedAt());
    }

    private static String toCsv(QueryResult result) {
        StringBuilder csv = new StringBuilder();
        csv.append(
                        result.columns().stream()
                                .map(QueryResult.ResultColumn::label)
                                .map(DefaultQueryOrchestrationService::csvCell)
                                .collect(java.util.stream.Collectors.joining(",")))
                .append('\n');
        for (QueryResult.ResultRow row : result.rows()) {
            Map<String, String> values = new LinkedHashMap<>();
            row.cells().forEach(cell -> values.put(cell.columnId(), cell.value()));
            csv.append(
                            result.columns().stream()
                                    .map(column -> values.get(column.columnId()))
                                    .map(DefaultQueryOrchestrationService::csvCell)
                                    .collect(java.util.stream.Collectors.joining(",")))
                    .append('\n');
        }
        return csv.toString();
    }

    private static String csvCell(String value) {
        String safe = value == null ? "" : value;
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe;
        }
        return '"' + safe.replace("\"", "\"\"") + '"';
    }

    private static boolean retryable(ErrorCode errorCode) {
        return switch (errorCode) {
            case DATASOURCE_ERROR, MODEL_ERROR, QUERY_RATE_LIMITED, QUERY_TIMEOUT -> true;
            default -> false;
        };
    }

    private static String submissionFingerprint(QuerySubmissionRequest request) {
        return sha256(
                String.join(
                        "|",
                        nullToEmpty(request.conversationId()),
                        request.semanticModelVersion(),
                        request.question()));
    }

    private static String clarificationFingerprint(QueryClarificationAnswer answer) {
        return sha256(
                answer.answers().stream()
                        .map(value -> value.questionId() + "=" + value.value())
                        .sorted()
                        .collect(java.util.stream.Collectors.joining("|")));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private record IdempotencyKey(String subjectId, String idempotencyKey) {}

    private record IdempotencyBinding(String fingerprint, String queryId) {}

    private record Cancellation(
            boolean accepted,
            boolean propagateToProxy,
            Future<?> future,
            RequestContext requestContext) {

        static Cancellation rejected(RequestContext requestContext) {
            return new Cancellation(false, false, null, requestContext);
        }
    }

    private record ExportSnapshot(
            String domainId, ApprovedQueryResult result, List<String> maskedOutputIds) {}

    private static final class SessionRecord {

        private final String queryId;
        private final String conversationId;
        private final SubjectContext subject;
        private final String semanticModelVersion;
        private final String originalQuestion;
        private final Instant createdAt;
        private final int eventHistoryCapacity;
        private final Clock clock;
        private final ArrayDeque<QueryStreamEvent> events = new ArrayDeque<>();
        private final List<Consumer<QueryStreamEvent>> subscribers = new ArrayList<>();
        private final Map<String, String> clarificationIdempotency = new HashMap<>();
        private String workingQuestion;
        private RequestContext requestContext;
        private QuerySession.State state = QuerySession.State.SUBMITTED;
        private long sequence = 1;
        private Instant updatedAt;
        private QueryValidationResult validation;
        private ApprovedQueryResult execution;
        private QuerySession.ResultMetadata resultMetadata;
        private QuerySession.Failure failure;
        private Future<?> future;
        private boolean cancellationRequested;
        private int clarificationAttempts;
        private String domainId;
        private List<String> maskedOutputIds = List.of();

        SessionRecord(
                String queryId,
                String conversationId,
                SubjectContext subject,
                String semanticModelVersion,
                String question,
                RequestContext requestContext,
                Instant createdAt,
                int eventHistoryCapacity,
                Clock clock) {
            this.queryId = queryId;
            this.conversationId = conversationId;
            this.subject = subject;
            this.semanticModelVersion = semanticModelVersion;
            this.originalQuestion = question;
            this.workingQuestion = question;
            this.requestContext = requestContext;
            this.createdAt = createdAt;
            this.updatedAt = createdAt;
            this.eventHistoryCapacity = eventHistoryCapacity;
            this.clock = clock;
            addEvent(false);
        }

        synchronized String queryId() {
            return queryId;
        }

        synchronized String ownerId() {
            return subject.subjectId();
        }

        synchronized SubjectContext subject() {
            return subject;
        }

        synchronized String semanticModelVersion() {
            return semanticModelVersion;
        }

        synchronized String workingQuestion() {
            return workingQuestion;
        }

        synchronized RequestContext requestContext() {
            return requestContext;
        }

        synchronized Instant updatedAt() {
            return updatedAt;
        }

        synchronized boolean isTerminal() {
            return terminal(state);
        }

        synchronized QuerySession snapshot() {
            return new QuerySession(
                    ContractVersions.V1,
                    queryId,
                    conversationId,
                    semanticModelVersion,
                    originalQuestion,
                    state,
                    sequence,
                    createdAt,
                    updatedAt,
                    validation,
                    execution,
                    resultMetadata,
                    failure);
        }

        synchronized void attachFuture(Future<?> future) {
            this.future = future;
            if (cancellationRequested) {
                future.cancel(true);
            }
        }

        boolean begin(QuerySession.State next) {
            QueryValidationResult currentValidation;
            synchronized (this) {
                currentValidation = validation;
            }
            return advance(next, currentValidation);
        }

        boolean beginCompilation(QueryValidationResult value) {
            return advance(QuerySession.State.COMPILING, value);
        }

        private boolean advance(QuerySession.State next, QueryValidationResult value) {
            List<Consumer<QueryStreamEvent>> targets;
            QueryStreamEvent event;
            synchronized (this) {
                if (cancellationRequested || terminal(state)) {
                    return false;
                }
                validation = value;
                execution = null;
                resultMetadata = null;
                failure = null;
                event = transitionLocked(next, false);
                targets = List.copyOf(subscribers);
            }
            publish(targets, event);
            return true;
        }

        void clarificationRequired(QueryValidationResult value) {
            transition(QuerySession.State.CLARIFICATION_REQUIRED, value, null, null, null, true);
        }

        void reject(QueryValidationResult value) {
            transition(
                    QuerySession.State.REJECTED,
                    value,
                    null,
                    null,
                    new QuerySession.Failure(
                            ErrorCode.QUERY_IR_INVALID, "QUERY_IR_REJECTED", false),
                    true);
        }

        void complete(
                ApprovedQueryResult result,
                QuerySession.ResultMetadata metadata,
                String completedDomainId,
                List<String> completedMaskedOutputIds) {
            QueryValidationResult currentValidation;
            synchronized (this) {
                domainId = completedDomainId;
                maskedOutputIds = List.copyOf(completedMaskedOutputIds);
                currentValidation = validation;
            }
            transition(
                    QuerySession.State.COMPLETED, currentValidation, result, metadata, null, true);
        }

        void fail(ErrorCode errorCode, String reasonCode, boolean retryable) {
            synchronized (this) {
                if (terminal(state) || cancellationRequested) {
                    return;
                }
            }
            failTransition(errorCode, reasonCode, retryable);
        }

        void failCancellation(ErrorCode errorCode, String reasonCode, boolean retryable) {
            synchronized (this) {
                if (terminal(state)) {
                    return;
                }
            }
            failTransition(errorCode, reasonCode, retryable);
        }

        private void failTransition(ErrorCode errorCode, String reasonCode, boolean retryable) {
            QueryValidationResult currentValidation;
            synchronized (this) {
                currentValidation = validation;
            }
            transition(
                    QuerySession.State.FAILED,
                    currentValidation,
                    null,
                    null,
                    new QuerySession.Failure(errorCode, reasonCode, retryable),
                    true);
        }

        void cancelled() {
            QueryValidationResult currentValidation;
            synchronized (this) {
                if (terminal(state)) {
                    return;
                }
                currentValidation = validation;
            }
            transition(
                    QuerySession.State.CANCELLED,
                    currentValidation,
                    null,
                    null,
                    new QuerySession.Failure(
                            ErrorCode.QUERY_CANCELLED, "CANCELLED_BY_CALLER", false),
                    true);
        }

        synchronized Cancellation requestCancellation() {
            if (terminal(state) || cancellationRequested) {
                return Cancellation.rejected(requestContext);
            }
            cancellationRequested = true;
            return new Cancellation(
                    true, state == QuerySession.State.EXECUTING, future, requestContext);
        }

        synchronized String clarificationFingerprint(String key) {
            return clarificationIdempotency.get(key);
        }

        synchronized String acceptClarification(
                QueryClarificationAnswer answer,
                String fingerprint,
                RequestContext nextRequestContext,
                int maximumAttempts) {
            if (state != QuerySession.State.CLARIFICATION_REQUIRED
                    || validation == null
                    || validation.clarification() == null) {
                throw new QueryOrchestrationException(ErrorCode.QUERY_STATE_CONFLICT);
            }
            if (clarificationAttempts >= maximumAttempts) {
                throw new QueryOrchestrationException(ErrorCode.QUERY_STATE_CONFLICT);
            }
            Set<String> expected =
                    validation.clarification().questions().stream()
                            .map(question -> question.clarificationId())
                            .collect(java.util.stream.Collectors.toUnmodifiableSet());
            Set<String> supplied = new HashSet<>();
            for (QueryClarificationAnswer.Answer value : answer.answers()) {
                if (!supplied.add(value.questionId())) {
                    throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
                }
            }
            if (!supplied.equals(expected)) {
                throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
            }
            String clarification =
                    answer.answers().stream()
                            .sorted(
                                    Comparator.comparing(
                                            QueryClarificationAnswer.Answer::questionId))
                            .map(value -> value.questionId() + ": " + value.value())
                            .collect(java.util.stream.Collectors.joining("\n"));
            String nextQuestion = workingQuestion + "\n\nClarification answers:\n" + clarification;
            if (nextQuestion.length() > MAXIMUM_QUESTION_LENGTH) {
                throw new QueryOrchestrationException(ErrorCode.REQUEST_VALIDATION_FAILED);
            }
            clarificationIdempotency.put(answer.idempotencyKey(), fingerprint);
            clarificationAttempts++;
            workingQuestion = nextQuestion;
            requestContext = nextRequestContext;
            cancellationRequested = false;
            validation = null;
            execution = null;
            resultMetadata = null;
            failure = null;
            QueryStreamEvent event = transitionLocked(QuerySession.State.SUBMITTED, false);
            publish(List.copyOf(subscribers), event);
            return nextQuestion;
        }

        synchronized QueryEventSubscription subscribe(
                long afterSequence, Consumer<QueryStreamEvent> consumer) {
            subscribers.add(consumer);
            try {
                events.stream().filter(event -> event.sequence() > afterSequence).forEach(consumer);
            } catch (RuntimeException exception) {
                subscribers.remove(consumer);
                throw exception;
            }
            return () -> unsubscribe(consumer);
        }

        synchronized ExportSnapshot exportSnapshot() {
            if (state != QuerySession.State.COMPLETED || execution == null || domainId == null) {
                throw new QueryOrchestrationException(ErrorCode.QUERY_STATE_CONFLICT);
            }
            return new ExportSnapshot(domainId, execution, maskedOutputIds);
        }

        private void transition(
                QuerySession.State next,
                QueryValidationResult nextValidation,
                ApprovedQueryResult nextExecution,
                QuerySession.ResultMetadata nextMetadata,
                QuerySession.Failure nextFailure,
                boolean terminalEvent) {
            List<Consumer<QueryStreamEvent>> targets;
            QueryStreamEvent event;
            synchronized (this) {
                if (terminal(state)) {
                    return;
                }
                validation = nextValidation;
                execution = nextExecution;
                resultMetadata = nextMetadata;
                failure = nextFailure;
                event = transitionLocked(next, terminalEvent);
                targets = List.copyOf(subscribers);
            }
            publish(targets, event);
        }

        private QueryStreamEvent transitionLocked(QuerySession.State next, boolean terminalEvent) {
            if (!allowedTransition(state, next)) {
                throw new IllegalStateException(
                        "Invalid query state transition: " + state + " -> " + next);
            }
            state = next;
            sequence++;
            updatedAt = Instant.now(clock);
            return addEvent(terminalEvent);
        }

        private QueryStreamEvent addEvent(boolean terminalEvent) {
            QueryStreamEvent event =
                    new QueryStreamEvent(
                            ContractVersions.V1,
                            queryId,
                            sequence,
                            terminalEvent
                                    ? QueryStreamEvent.EventType.TERMINAL
                                    : QueryStreamEvent.EventType.STATE_CHANGED,
                            state,
                            updatedAt,
                            snapshot());
            events.addLast(event);
            while (events.size() > eventHistoryCapacity) {
                events.removeFirst();
            }
            return event;
        }

        private void publish(List<Consumer<QueryStreamEvent>> targets, QueryStreamEvent event) {
            for (Consumer<QueryStreamEvent> consumer : targets) {
                try {
                    consumer.accept(event);
                } catch (RuntimeException exception) {
                    unsubscribe(consumer);
                }
            }
        }

        private synchronized void unsubscribe(Consumer<QueryStreamEvent> consumer) {
            subscribers.remove(consumer);
        }

        private static boolean terminal(QuerySession.State value) {
            return switch (value) {
                case REJECTED, COMPLETED, CANCELLED, FAILED -> true;
                default -> false;
            };
        }

        private static boolean allowedTransition(
                QuerySession.State current, QuerySession.State next) {
            if (next == QuerySession.State.FAILED || next == QuerySession.State.CANCELLED) {
                return !terminal(current);
            }
            return switch (current) {
                case SUBMITTED -> next == QuerySession.State.GENERATING_IR;
                case GENERATING_IR ->
                        next == QuerySession.State.CLARIFICATION_REQUIRED
                                || next == QuerySession.State.REJECTED
                                || next == QuerySession.State.COMPILING;
                case CLARIFICATION_REQUIRED -> next == QuerySession.State.SUBMITTED;
                case COMPILING -> next == QuerySession.State.APPLYING_POLICY;
                case APPLYING_POLICY -> next == QuerySession.State.EXECUTING;
                case EXECUTING -> next == QuerySession.State.COMPLETED;
                case REJECTED, COMPLETED, CANCELLED, FAILED -> false;
            };
        }
    }
}
