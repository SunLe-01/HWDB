package com.huaweidb.queryexecution.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryCancellationRequest;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.queryexecution.AuthorizationScopeHasher;
import com.huaweidb.queryexecution.QueryEngineRouter;
import com.huaweidb.queryexecution.QueryExecutionException;
import com.huaweidb.queryexecution.QueryExecutionGateway;
import com.huaweidb.sqlpolicy.ApprovedSql;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
class HttpQueryExecutionGateway implements QueryExecutionGateway {

    private static final Duration QUERY_PROXY_RESPONSE_GRACE = Duration.ofSeconds(1);
    private static final String SERVICE_IDENTITY_HEADER = "X-HuaweiDB-Service-Identity";
    private static final String TIMESTAMP_HEADER = "X-HuaweiDB-Timestamp";
    private static final String SIGNATURE_HEADER = "X-HuaweiDB-Signature";

    private final HuaweiDbProperties properties;
    private final ObjectMapper objectMapper;
    private final AuditRecorder auditRecorder;
    private final QueryEngineRouter engineRouter;
    private final RestClient restClient;
    private final Clock clock;

    @Autowired
    HttpQueryExecutionGateway(
            HuaweiDbProperties properties, ObjectMapper objectMapper, AuditRecorder auditRecorder) {
        this(
                properties,
                objectMapper,
                auditRecorder,
                new ConfiguredQueryEngineRouter(properties),
                createClient(properties),
                Clock.systemUTC());
    }

    HttpQueryExecutionGateway(
            HuaweiDbProperties properties,
            ObjectMapper objectMapper,
            AuditRecorder auditRecorder,
            RestClient restClient,
            Clock clock) {
        this(
                properties,
                objectMapper,
                auditRecorder,
                new ConfiguredQueryEngineRouter(properties),
                restClient,
                clock);
    }

    HttpQueryExecutionGateway(
            HuaweiDbProperties properties,
            ObjectMapper objectMapper,
            AuditRecorder auditRecorder,
            QueryEngineRouter engineRouter,
            RestClient restClient,
            Clock clock) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.auditRecorder = auditRecorder;
        this.engineRouter = engineRouter;
        this.restClient = restClient;
        this.clock = clock;
    }

    @Override
    public ApprovedQueryResult execute(
            CompiledQuery compiledQuery,
            ApprovedSql approvedSql,
            SubjectContext subject,
            RequestContext requestContext) {
        long started = System.nanoTime();
        Instant issuedAt = Instant.now(clock);
        ExecuteApprovedQuery request =
                new ExecuteApprovedQuery(
                        ContractVersions.V1,
                        requestContext.requestId(),
                        requestContext.traceId(),
                        compiledQuery.queryId(),
                        properties.queryProxy().serviceIdentity(),
                        subject.subjectId(),
                        AuthorizationScopeHasher.hash(subject),
                        compiledQuery.domainId(),
                        engineRouter.route(compiledQuery.domainId(), subject),
                        compiledQuery.semanticModelVersion(),
                        compiledQuery.policyVersion(),
                        compiledQuery.irHash(),
                        approvedSql.astHash(),
                        approvedSql.sql(),
                        approvedSql.parameters(),
                        approvedSql.referencedTables(),
                        approvedSql.referencedColumns(),
                        approvedSql.allowedFunctions(),
                        approvedSql.maskedOutputIds(),
                        properties.queryProxy().readTimeout().toMillis(),
                        approvedSql.maxRows(),
                        approvedSql.maxCost(),
                        compiledQuery.expectedCost(),
                        issuedAt,
                        issuedAt.plus(properties.queryProxy().requestTtl()));
        try {
            byte[] body = objectMapper.writeValueAsBytes(request);
            String signature =
                    ServiceRequestSignature.sign(
                            properties
                                    .security()
                                    .serviceSigningKey()
                                    .reveal()
                                    .getBytes(StandardCharsets.UTF_8),
                            request.serviceIdentity(),
                            issuedAt,
                            body);
            ApprovedQueryResult result =
                    restClient
                            .post()
                            .uri("/internal/v1/queries/execute")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(SERVICE_IDENTITY_HEADER, request.serviceIdentity())
                            .header(TIMESTAMP_HEADER, issuedAt.toString())
                            .header(SIGNATURE_HEADER, signature)
                            .body(body)
                            .retrieve()
                            .body(ApprovedQueryResult.class);
            if (result == null
                    || !request.requestId().equals(result.requestId())
                    || !request.queryId().equals(result.queryId())) {
                throw new QueryExecutionException(ErrorCode.DATASOURCE_ERROR, null);
            }
            audit(
                    subject,
                    compiledQuery,
                    approvedSql,
                    result,
                    AuditEvent.Outcome.SUCCESS,
                    "EXECUTED",
                    elapsedMillis(started));
            return result;
        } catch (RestClientResponseException exception) {
            audit(
                    subject,
                    compiledQuery,
                    approvedSql,
                    null,
                    AuditEvent.Outcome.FAILED,
                    "PROXY_REJECTED",
                    elapsedMillis(started));
            throw new QueryExecutionException(mapProxyFailure(exception), exception);
        } catch (QueryExecutionException exception) {
            audit(
                    subject,
                    compiledQuery,
                    approvedSql,
                    null,
                    AuditEvent.Outcome.FAILED,
                    "INVALID_PROXY_RESPONSE",
                    elapsedMillis(started));
            throw exception;
        } catch (JacksonException | RestClientException exception) {
            audit(
                    subject,
                    compiledQuery,
                    approvedSql,
                    null,
                    AuditEvent.Outcome.FAILED,
                    "PROXY_FAILED",
                    elapsedMillis(started));
            throw new QueryExecutionException(ErrorCode.DATASOURCE_ERROR, exception);
        }
    }

    @Override
    public void cancel(String queryId, String targetRequestId, RequestContext requestContext) {
        Instant issuedAt = Instant.now(clock);
        QueryCancellationRequest request =
                new QueryCancellationRequest(
                        ContractVersions.V1,
                        "cancel-" + UUID.randomUUID(),
                        requestContext.traceId(),
                        targetRequestId,
                        queryId,
                        properties.queryProxy().serviceIdentity(),
                        issuedAt,
                        issuedAt.plus(properties.queryProxy().requestTtl()));
        try {
            byte[] body = objectMapper.writeValueAsBytes(request);
            String signature =
                    ServiceRequestSignature.sign(
                            properties
                                    .security()
                                    .serviceSigningKey()
                                    .reveal()
                                    .getBytes(StandardCharsets.UTF_8),
                            request.serviceIdentity(),
                            issuedAt,
                            body);
            restClient
                    .post()
                    .uri("/internal/v1/queries/cancel")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(SERVICE_IDENTITY_HEADER, request.serviceIdentity())
                    .header(TIMESTAMP_HEADER, issuedAt.toString())
                    .header(SIGNATURE_HEADER, signature)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (JacksonException | RestClientException exception) {
            throw new QueryExecutionException(ErrorCode.DATASOURCE_ERROR, exception);
        }
    }

    private void audit(
            SubjectContext subject,
            CompiledQuery query,
            ApprovedSql approvedSql,
            ApprovedQueryResult result,
            AuditEvent.Outcome outcome,
            String reason,
            long elapsedMs) {
        List<AuditEvent.AuditAttribute> attributes =
                result == null
                        ? List.of(
                                new AuditEvent.AuditAttribute("ast_hash", approvedSql.astHash()),
                                new AuditEvent.AuditAttribute("execution_outcome", reason),
                                new AuditEvent.AuditAttribute(
                                        "duration_ms", Long.toString(elapsedMs)),
                                new AuditEvent.AuditAttribute("cache_hit", "false"))
                        : List.of(
                                new AuditEvent.AuditAttribute("ast_hash", approvedSql.astHash()),
                                new AuditEvent.AuditAttribute("execution_outcome", reason),
                                new AuditEvent.AuditAttribute(
                                        "data_source_id", result.summary().dataSourceId()),
                                new AuditEvent.AuditAttribute(
                                        "row_count", Long.toString(result.summary().rowCount())),
                                new AuditEvent.AuditAttribute(
                                        "scanned_rows",
                                        result.summary().scannedRows() == null
                                                ? "unknown"
                                                : Long.toString(result.summary().scannedRows())),
                                new AuditEvent.AuditAttribute(
                                        "duration_ms",
                                        Long.toString(result.summary().durationMs())),
                                new AuditEvent.AuditAttribute(
                                        "cache_hit", Boolean.toString(result.cacheHit())));
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.QUERY_EXECUTION,
                        subject.subjectId(),
                        outcome,
                        "query",
                        query.queryId(),
                        attributes));
    }

    private static long elapsedMillis(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private ErrorCode mapProxyFailure(RestClientResponseException exception) {
        int statusCode = exception.getStatusCode().value();
        return switch (statusCode) {
            case 403 -> ErrorCode.SQL_POLICY_REJECTED;
            case 409 -> ErrorCode.QUERY_CANCELLED;
            case 422 -> ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED;
            case 429 ->
                    proxyErrorCode(exception) == ErrorCode.QUERY_COST_LIMIT_EXCEEDED
                            ? ErrorCode.QUERY_COST_LIMIT_EXCEEDED
                            : ErrorCode.QUERY_RATE_LIMITED;
            case 504 -> ErrorCode.QUERY_TIMEOUT;
            case 503 -> ErrorCode.QUERY_ENGINE_UNAVAILABLE;
            default -> ErrorCode.DATASOURCE_ERROR;
        };
    }

    private ErrorCode proxyErrorCode(RestClientResponseException exception) {
        try {
            String value =
                    objectMapper
                            .readTree(exception.getResponseBodyAsByteArray())
                            .path("error_code")
                            .asText();
            return ErrorCode.valueOf(value);
        } catch (JacksonException | IllegalArgumentException ignored) {
            return null;
        }
    }

    private static RestClient createClient(HuaweiDbProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.queryProxy().connectTimeout());
        requestFactory.setReadTimeout(transportReadTimeout(properties.queryProxy().readTimeout()));
        return RestClient.builder()
                .baseUrl(properties.queryProxy().endpoint())
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    static Duration transportReadTimeout(Duration executionTimeout) {
        // Allow Query Proxy to convert its database timeout into an authenticated 504 response.
        return executionTimeout.plus(QUERY_PROXY_RESPONSE_GRACE);
    }
}
