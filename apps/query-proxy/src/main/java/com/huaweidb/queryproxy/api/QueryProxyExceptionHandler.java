package com.huaweidb.queryproxy.api;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class QueryProxyExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(QueryProxyExceptionHandler.class);
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final Map<ErrorCode, HttpStatus> STATUSES = statuses();
    private static final Map<ErrorCode, String> DETAILS = details();

    @ExceptionHandler(QueryProxyException.class)
    public ResponseEntity<ProblemDetail> handleProxyFailure(
            QueryProxyException exception, HttpServletRequest request) {
        return response(exception.errorCode(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(
            HttpMessageNotReadableException ignored, HttpServletRequest request) {
        return response(ErrorCode.REQUEST_VALIDATION_FAILED, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception exception, HttpServletRequest request) {
        LOGGER.error(
                "Unhandled Query Proxy failure, exception_type={}", exception.getClass().getName());
        return response(ErrorCode.INTERNAL_ERROR, request);
    }

    private static ResponseEntity<ProblemDetail> response(
            ErrorCode errorCode, HttpServletRequest request) {
        HttpStatus status = STATUSES.getOrDefault(errorCode, HttpStatus.INTERNAL_SERVER_ERROR);
        String requestId = safeRequestId(request);
        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        status,
                        DETAILS.getOrDefault(errorCode, "The request could not be completed."));
        problem.setTitle(errorCode.title());
        problem.setType(
                URI.create(
                        "urn:huaweidb:problem:"
                                + errorCode.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("contract_version", ContractVersions.V1);
        problem.setProperty("error_code", errorCode.name());
        problem.setProperty("request_id", requestId);
        problem.setProperty("trace_id", "0".repeat(32));
        problem.setProperty("timestamp", Instant.now());
        return ResponseEntity.status(status)
                .header("X-Request-ID", requestId)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static String safeRequestId(HttpServletRequest request) {
        Object attribute = request.getAttribute("huaweidb.request-id");
        if (attribute instanceof String value && SAFE_ID.matcher(value).matches()) {
            return value;
        }
        return "proxy-" + UUID.randomUUID();
    }

    private static Map<ErrorCode, HttpStatus> statuses() {
        EnumMap<ErrorCode, HttpStatus> result = new EnumMap<>(ErrorCode.class);
        result.put(ErrorCode.SERVICE_AUTHENTICATION_FAILED, HttpStatus.UNAUTHORIZED);
        result.put(ErrorCode.SQL_POLICY_REJECTED, HttpStatus.FORBIDDEN);
        result.put(ErrorCode.QUERY_ENGINE_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE);
        result.put(ErrorCode.QUERY_COST_LIMIT_EXCEEDED, HttpStatus.TOO_MANY_REQUESTS);
        result.put(ErrorCode.QUERY_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
        result.put(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED, HttpStatus.UNPROCESSABLE_CONTENT);
        result.put(ErrorCode.QUERY_CANCELLED, HttpStatus.CONFLICT);
        result.put(ErrorCode.QUERY_TIMEOUT, HttpStatus.GATEWAY_TIMEOUT);
        result.put(ErrorCode.DATASOURCE_ERROR, HttpStatus.BAD_GATEWAY);
        result.put(ErrorCode.REQUEST_VALIDATION_FAILED, HttpStatus.BAD_REQUEST);
        result.put(ErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        return Map.copyOf(result);
    }

    private static Map<ErrorCode, String> details() {
        EnumMap<ErrorCode, String> result = new EnumMap<>(ErrorCode.class);
        result.put(
                ErrorCode.SERVICE_AUTHENTICATION_FAILED,
                "Valid service authentication is required.");
        result.put(ErrorCode.SQL_POLICY_REJECTED, "The approved query failed proxy verification.");
        result.put(ErrorCode.QUERY_ENGINE_UNAVAILABLE, "The approved query engine is unavailable.");
        result.put(ErrorCode.QUERY_COST_LIMIT_EXCEEDED, "The query exceeded its cost budget.");
        result.put(ErrorCode.QUERY_RATE_LIMITED, "The query admission limit was reached.");
        result.put(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED, "The query exceeded its result limit.");
        result.put(ErrorCode.QUERY_CANCELLED, "The query was cancelled.");
        result.put(ErrorCode.QUERY_TIMEOUT, "The query did not complete within its time limit.");
        result.put(ErrorCode.DATASOURCE_ERROR, "The data source could not complete the request.");
        result.put(ErrorCode.REQUEST_VALIDATION_FAILED, "The request is not valid.");
        result.put(ErrorCode.INTERNAL_ERROR, "The request could not be completed.");
        return Map.copyOf(result);
    }
}
