package com.huaweidb.querycompiler;

public final class QueryCompilationException extends RuntimeException {

    private final Reason reason;

    public QueryCompilationException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public QueryCompilationException(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        VALIDATED_IR_REQUIRED,
        VALIDATION_CONTEXT_MISMATCH,
        ALLOWLIST_OBJECT_UNAVAILABLE,
        JOIN_PATH_UNAVAILABLE,
        FORMULA_INVALID,
        UNSUPPORTED_QUERY_SHAPE,
        GENERATED_SQL_INVALID
    }
}
