package com.huaweidb.queryproxy.api;

import com.huaweidb.contracts.v1.ErrorCode;

public final class QueryProxyException extends RuntimeException {

    private final ErrorCode errorCode;

    public QueryProxyException(ErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public QueryProxyException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.name(), cause);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
