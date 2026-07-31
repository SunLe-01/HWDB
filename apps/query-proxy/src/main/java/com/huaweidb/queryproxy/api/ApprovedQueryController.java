package com.huaweidb.queryproxy.api;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryCancellationRequest;
import com.huaweidb.queryproxy.execution.QueryExecutionAuditLogger;
import com.huaweidb.queryproxy.execution.QueryProxyService;
import com.huaweidb.queryproxy.execution.RunningQueryRegistry;
import com.huaweidb.queryproxy.security.ServiceRequestAuthenticator;
import com.huaweidb.queryproxy.verification.ApprovedQueryVerifier;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/internal/v1/queries")
public class ApprovedQueryController {

    static final String SERVICE_IDENTITY_HEADER = "X-HuaweiDB-Service-Identity";
    static final String TIMESTAMP_HEADER = "X-HuaweiDB-Timestamp";
    static final String SIGNATURE_HEADER = "X-HuaweiDB-Signature";
    private static final int MAXIMUM_BODY_BYTES = 256 * 1024;

    private final ServiceRequestAuthenticator authenticator;
    private final ApprovedQueryVerifier verifier;
    private final QueryProxyService queryProxyService;
    private final RunningQueryRegistry runningQueries;
    private final QueryExecutionAuditLogger auditLogger;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    ApprovedQueryController(
            ServiceRequestAuthenticator authenticator,
            ApprovedQueryVerifier verifier,
            QueryProxyService queryProxyService,
            RunningQueryRegistry runningQueries,
            QueryExecutionAuditLogger auditLogger,
            ObjectMapper objectMapper,
            Validator validator) {
        this.authenticator = authenticator;
        this.verifier = verifier;
        this.queryProxyService = queryProxyService;
        this.runningQueries = runningQueries;
        this.auditLogger = auditLogger;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @PostMapping(
            path = "/execute",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApprovedQueryResult> execute(
            @RequestHeader(value = SERVICE_IDENTITY_HEADER, required = false)
                    String serviceIdentity,
            @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
            @RequestBody byte[] body,
            HttpServletRequest servletRequest) {
        requireBodySize(body);
        Instant authenticatedAt =
                authenticator.authenticate(serviceIdentity, timestamp, signature, body);
        ExecuteApprovedQuery request = deserialize(body);
        servletRequest.setAttribute("huaweidb.request-id", request.requestId());
        requireValid(request);
        VerifiedQuery verified = verifier.verify(request, authenticatedAt);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Request-ID", request.requestId())
                .header("X-Trace-ID", request.traceId())
                .body(queryProxyService.execute(verified));
    }

    @PostMapping(path = "/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> cancel(
            @RequestHeader(value = SERVICE_IDENTITY_HEADER, required = false)
                    String serviceIdentity,
            @RequestHeader(value = TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature,
            @RequestBody byte[] body,
            HttpServletRequest servletRequest) {
        requireBodySize(body);
        Instant authenticatedAt =
                authenticator.authenticate(serviceIdentity, timestamp, signature, body);
        QueryCancellationRequest request = deserializeCancellation(body);
        servletRequest.setAttribute("huaweidb.request-id", request.requestId());
        requireValidCancellation(request);
        authenticator.requireBoundLifetime(
                request.serviceIdentity(),
                request.issuedAt(),
                request.expiresAt(),
                authenticatedAt);
        boolean cancelled = runningQueries.cancel(request.targetRequestId(), request.queryId());
        auditLogger.cancellation(request, cancelled);
        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .header("X-Request-ID", request.requestId())
                .header("X-Trace-ID", request.traceId())
                .build();
    }

    private ExecuteApprovedQuery deserialize(byte[] body) {
        try {
            return objectMapper.readValue(body, ExecuteApprovedQuery.class);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED, exception);
        }
    }

    private QueryCancellationRequest deserializeCancellation(byte[] body) {
        try {
            return objectMapper.readValue(body, QueryCancellationRequest.class);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED, exception);
        }
    }

    private void requireValid(ExecuteApprovedQuery request) {
        Set<ConstraintViolation<ExecuteApprovedQuery>> violations = validator.validate(request);
        if (!violations.isEmpty()
                || hasDuplicates(request.referencedTables())
                || hasDuplicates(request.referencedColumns())
                || hasDuplicates(request.allowedFunctions())
                || hasDuplicates(request.maskedOutputIds())) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
    }

    private void requireValidCancellation(QueryCancellationRequest request) {
        if (!validator.validate(request).isEmpty()) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
    }

    private static void requireBodySize(byte[] body) {
        if (body.length == 0 || body.length > MAXIMUM_BODY_BYTES) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
    }

    private static boolean hasDuplicates(java.util.List<?> values) {
        return Set.copyOf(values).size() != values.size();
    }
}
