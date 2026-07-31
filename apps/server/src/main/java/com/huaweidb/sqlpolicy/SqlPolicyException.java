package com.huaweidb.sqlpolicy;

public final class SqlPolicyException extends RuntimeException {

    private final Reason reason;

    public SqlPolicyException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public SqlPolicyException(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        CONTEXT_MISMATCH,
        PARSE_FAILED,
        STATEMENT_NOT_ALLOWED,
        OBJECT_MISMATCH,
        FUNCTION_NOT_ALLOWED,
        PARAMETER_MISMATCH,
        POLICY_FIELD_UNAVAILABLE,
        POLICY_REWRITE_FAILED
    }
}
