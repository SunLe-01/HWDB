package com.huaweidb.contracts.v1;

public enum ErrorCode {
    AUTHENTICATION_FAILED("Authentication failed"),
    AUTHORIZATION_DENIED("Authorization denied"),
    SEMANTIC_AMBIGUITY("Semantic clarification required"),
    QUERY_IR_INVALID("Query IR is invalid"),
    SQL_POLICY_REJECTED("SQL policy rejected the query"),
    SERVICE_AUTHENTICATION_FAILED("Service authentication failed"),
    QUERY_ENGINE_UNAVAILABLE("Requested analytical engine is unavailable"),
    QUERY_COST_LIMIT_EXCEEDED("Query cost budget exceeded"),
    QUERY_RATE_LIMITED("Query rate limit exceeded"),
    QUERY_RESULT_LIMIT_EXCEEDED("Query result limit exceeded"),
    QUERY_CANCELLED("Query was cancelled"),
    QUERY_STATE_CONFLICT("Query state conflict"),
    IDEMPOTENCY_CONFLICT("Idempotency key conflict"),
    QUERY_TIMEOUT("Query timed out"),
    DATASOURCE_ERROR("Data source request failed"),
    MODEL_ERROR("Model request failed"),
    REQUEST_VALIDATION_FAILED("Request validation failed"),
    RESOURCE_NOT_FOUND("Resource not found"),
    INTERNAL_ERROR("Internal request failure");

    private final String title;

    ErrorCode(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
