package com.huaweidb.api.error;

import com.huaweidb.contracts.v1.ErrorCode;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {

    private static final Map<ErrorCode, HttpStatus> STATUS_BY_CODE = statuses();

    private final ErrorCode errorCode;

    public ApiException(ErrorCode errorCode) {
        super(errorCode.title());
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public HttpStatus status() {
        return STATUS_BY_CODE.get(errorCode);
    }

    private static Map<ErrorCode, HttpStatus> statuses() {
        EnumMap<ErrorCode, HttpStatus> statuses = new EnumMap<>(ErrorCode.class);
        statuses.put(ErrorCode.AUTHENTICATION_FAILED, HttpStatus.UNAUTHORIZED);
        statuses.put(ErrorCode.AUTHORIZATION_DENIED, HttpStatus.FORBIDDEN);
        statuses.put(ErrorCode.SEMANTIC_AMBIGUITY, HttpStatus.UNPROCESSABLE_CONTENT);
        statuses.put(ErrorCode.QUERY_IR_INVALID, HttpStatus.UNPROCESSABLE_CONTENT);
        statuses.put(ErrorCode.SQL_POLICY_REJECTED, HttpStatus.FORBIDDEN);
        statuses.put(ErrorCode.SERVICE_AUTHENTICATION_FAILED, HttpStatus.UNAUTHORIZED);
        statuses.put(ErrorCode.QUERY_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
        statuses.put(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED, HttpStatus.UNPROCESSABLE_CONTENT);
        statuses.put(ErrorCode.QUERY_CANCELLED, HttpStatus.CONFLICT);
        statuses.put(ErrorCode.QUERY_STATE_CONFLICT, HttpStatus.CONFLICT);
        statuses.put(ErrorCode.IDEMPOTENCY_CONFLICT, HttpStatus.CONFLICT);
        statuses.put(ErrorCode.QUERY_TIMEOUT, HttpStatus.GATEWAY_TIMEOUT);
        statuses.put(ErrorCode.DATASOURCE_ERROR, HttpStatus.BAD_GATEWAY);
        statuses.put(ErrorCode.MODEL_ERROR, HttpStatus.BAD_GATEWAY);
        statuses.put(ErrorCode.REQUEST_VALIDATION_FAILED, HttpStatus.BAD_REQUEST);
        statuses.put(ErrorCode.RESOURCE_NOT_FOUND, HttpStatus.NOT_FOUND);
        statuses.put(ErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        return Map.copyOf(statuses);
    }
}
