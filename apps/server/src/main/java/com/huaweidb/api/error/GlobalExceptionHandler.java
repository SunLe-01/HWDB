package com.huaweidb.api.error;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.model.ModelGatewayException;
import com.huaweidb.orchestration.QueryOrchestrationException;
import com.huaweidb.queryexecution.QueryExecutionException;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.schema.SchemaAuthorizationException;
import com.huaweidb.schema.SchemaRetrievalException;
import com.huaweidb.semantic.SemanticCatalogUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Map<ErrorCode, String> SAFE_DETAILS = safeDetails();

    private final RequestContextAccessor requestContextAccessor;
    private final Clock clock;

    @Autowired
    public GlobalExceptionHandler(RequestContextAccessor requestContextAccessor) {
        this(requestContextAccessor, Clock.systemUTC());
    }

    GlobalExceptionHandler(RequestContextAccessor requestContextAccessor, Clock clock) {
        this.requestContextAccessor = requestContextAccessor;
        this.clock = clock;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(
            ApiException exception, HttpServletRequest request) {
        return response(exception.errorCode(), exception.status(), request);
    }

    @ExceptionHandler(AuthenticationRejectedException.class)
    public ResponseEntity<ProblemDetail> handleAuthenticationRejected(
            AuthenticationRejectedException ignored, HttpServletRequest request) {
        return response(ErrorCode.AUTHENTICATION_FAILED, HttpStatus.UNAUTHORIZED, request);
    }

    @ExceptionHandler({
        BindException.class,
        ConstraintViolationException.class,
        HandlerMethodValidationException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentNotValidException.class,
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class
    })
    public ResponseEntity<ProblemDetail> handleValidationFailure(
            Exception ignored, HttpServletRequest request) {
        return response(ErrorCode.REQUEST_VALIDATION_FAILED, HttpStatus.BAD_REQUEST, request);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ProblemDetail> handleNotFound(
            Exception ignored, HttpServletRequest request) {
        return response(ErrorCode.RESOURCE_NOT_FOUND, HttpStatus.NOT_FOUND, request);
    }

    @ExceptionHandler(SemanticCatalogUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleSemanticCatalogUnavailable(
            SemanticCatalogUnavailableException ignored, HttpServletRequest request) {
        return response(ErrorCode.RESOURCE_NOT_FOUND, HttpStatus.NOT_FOUND, request);
    }

    @ExceptionHandler(QueryExecutionException.class)
    public ResponseEntity<ProblemDetail> handleQueryExecutionFailure(
            QueryExecutionException exception, HttpServletRequest request) {
        HttpStatus status =
                switch (exception.errorCode()) {
                    case QUERY_TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
                    case QUERY_RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
                    case QUERY_RESULT_LIMIT_EXCEEDED -> HttpStatus.UNPROCESSABLE_CONTENT;
                    case QUERY_CANCELLED -> HttpStatus.CONFLICT;
                    default -> HttpStatus.BAD_GATEWAY;
                };
        return response(exception.errorCode(), status, request);
    }

    @ExceptionHandler(ModelGatewayException.class)
    public ResponseEntity<ProblemDetail> handleModelFailure(
            ModelGatewayException ignored, HttpServletRequest request) {
        return response(ErrorCode.MODEL_ERROR, HttpStatus.BAD_GATEWAY, request);
    }

    @ExceptionHandler(QueryOrchestrationException.class)
    public ResponseEntity<ProblemDetail> handleOrchestrationFailure(
            QueryOrchestrationException exception, HttpServletRequest request) {
        return response(
                exception.errorCode(), new ApiException(exception.errorCode()).status(), request);
    }

    @ExceptionHandler(SchemaRetrievalException.class)
    public ResponseEntity<ProblemDetail> handleSchemaFailure(
            SchemaRetrievalException ignored, HttpServletRequest request) {
        return response(ErrorCode.DATASOURCE_ERROR, HttpStatus.BAD_GATEWAY, request);
    }

    @ExceptionHandler(SchemaAuthorizationException.class)
    public ResponseEntity<ProblemDetail> handleSchemaAuthorizationFailure(
            SchemaAuthorizationException ignored, HttpServletRequest request) {
        return response(ErrorCode.AUTHORIZATION_DENIED, HttpStatus.FORBIDDEN, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedFailure(
            Exception exception, HttpServletRequest request) {
        RequestContext requestContext = requestContextAccessor.requireCurrent();
        LOGGER.error(
                "Unhandled API failure for request_id={}, exception_type={}",
                requestContext.requestId(),
                exception.getClass().getName());
        return response(ErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    private ResponseEntity<ProblemDetail> response(
            ErrorCode errorCode, HttpStatus status, HttpServletRequest request) {
        RequestContext requestContext = requestContextAccessor.requireCurrent();
        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(status, SAFE_DETAILS.get(errorCode));
        problem.setType(problemType(errorCode));
        problem.setTitle(errorCode.title());
        problem.setInstance(requestInstance(request));
        problem.setProperty("contract_version", ContractVersions.V1);
        problem.setProperty("error_code", errorCode.name());
        problem.setProperty("request_id", requestContext.requestId());
        problem.setProperty("trace_id", requestContext.traceId());
        problem.setProperty("timestamp", Instant.now(clock));

        return ResponseEntity.status(status)
                .header("X-Request-ID", requestContext.requestId())
                .header("X-Trace-ID", requestContext.traceId())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static URI problemType(ErrorCode errorCode) {
        String name = errorCode.name().toLowerCase(Locale.ROOT).replace('_', '-');
        return URI.create("urn:huaweidb:problem:" + name);
    }

    private static URI requestInstance(HttpServletRequest request) {
        try {
            return URI.create(request.getRequestURI());
        } catch (IllegalArgumentException ignored) {
            return URI.create("/");
        }
    }

    private static Map<ErrorCode, String> safeDetails() {
        EnumMap<ErrorCode, String> details = new EnumMap<>(ErrorCode.class);
        details.put(ErrorCode.AUTHENTICATION_FAILED, "Valid authentication is required.");
        details.put(ErrorCode.AUTHORIZATION_DENIED, "The requested operation is not permitted.");
        details.put(ErrorCode.SEMANTIC_AMBIGUITY, "The request requires clarification.");
        details.put(ErrorCode.QUERY_IR_INVALID, "The structured query request is invalid.");
        details.put(ErrorCode.SQL_POLICY_REJECTED, "The query was rejected by policy.");
        details.put(
                ErrorCode.SERVICE_AUTHENTICATION_FAILED,
                "Valid service authentication is required.");
        details.put(ErrorCode.QUERY_RATE_LIMITED, "The query admission limit was reached.");
        details.put(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED, "The query exceeded its result limit.");
        details.put(ErrorCode.QUERY_CANCELLED, "The query was cancelled.");
        details.put(ErrorCode.QUERY_STATE_CONFLICT, "The query is not in the required state.");
        details.put(ErrorCode.IDEMPOTENCY_CONFLICT, "The idempotency key is already in use.");
        details.put(ErrorCode.QUERY_TIMEOUT, "The query did not complete within its time limit.");
        details.put(ErrorCode.DATASOURCE_ERROR, "The data source could not complete the request.");
        details.put(ErrorCode.MODEL_ERROR, "The model service could not complete the request.");
        details.put(ErrorCode.REQUEST_VALIDATION_FAILED, "The request is not valid.");
        details.put(ErrorCode.RESOURCE_NOT_FOUND, "The requested resource was not found.");
        details.put(ErrorCode.INTERNAL_ERROR, "The request could not be completed.");
        return Map.copyOf(details);
    }
}
