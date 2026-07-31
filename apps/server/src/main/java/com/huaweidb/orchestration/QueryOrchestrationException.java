package com.huaweidb.orchestration;

import com.huaweidb.contracts.v1.ErrorCode;
import java.util.Objects;

public final class QueryOrchestrationException extends RuntimeException {

    private final ErrorCode errorCode;

    public QueryOrchestrationException(ErrorCode errorCode) {
        super(Objects.requireNonNull(errorCode, "errorCode").name());
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
