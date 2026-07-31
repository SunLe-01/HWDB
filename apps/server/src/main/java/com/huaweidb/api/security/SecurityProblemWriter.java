package com.huaweidb.api.security;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.requestcontext.RequestContextAccessor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
final class SecurityProblemWriter {

    private final RequestContextAccessor requestContextAccessor;
    private final ObjectMapper objectMapper;

    SecurityProblemWriter(
            RequestContextAccessor requestContextAccessor, ObjectMapper objectMapper) {
        this.requestContextAccessor = requestContextAccessor;
        this.objectMapper = objectMapper;
    }

    void write(
            HttpServletRequest request,
            HttpServletResponse response,
            ErrorCode errorCode,
            HttpStatus status)
            throws IOException {
        RequestContext context = requestContextAccessor.requireCurrent();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, safeDetail(errorCode));
        problem.setType(
                URI.create(
                        "urn:huaweidb:problem:"
                                + errorCode.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setTitle(errorCode.title());
        problem.setInstance(safeInstance(request.getRequestURI()));
        problem.setProperty("contract_version", ContractVersions.V1);
        problem.setProperty("error_code", errorCode.name());
        problem.setProperty("request_id", context.requestId());
        problem.setProperty("trace_id", context.traceId());
        problem.setProperty("timestamp", Instant.now());

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("X-Request-ID", context.requestId());
        response.setHeader("X-Trace-ID", context.traceId());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private static String safeDetail(ErrorCode errorCode) {
        return switch (errorCode) {
            case AUTHENTICATION_FAILED -> "Valid authentication is required.";
            case AUTHORIZATION_DENIED -> "The requested operation is not permitted.";
            default -> "The request could not be completed.";
        };
    }

    private static URI safeInstance(String requestUri) {
        try {
            return URI.create(requestUri);
        } catch (IllegalArgumentException ignored) {
            return URI.create("/");
        }
    }
}
