package com.huaweidb.queryexecution;

import com.huaweidb.contracts.v1.ErrorCode;

public final class QueryExecutionException extends RuntimeException {

    private final ErrorCode errorCode;

    public QueryExecutionException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.name(), cause);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
