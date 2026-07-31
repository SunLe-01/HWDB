package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.QueryCancellationRequest;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.sql.SQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class QueryExecutionAuditLogger {

    private static final Logger AUDIT = LoggerFactory.getLogger("huaweidb.query-execution-audit");

    public void success(
            VerifiedQuery query, ApprovedQueryResult.ExecutionSummary summary, boolean cacheHit) {
        AUDIT.info(
                "outcome=SUCCESS request_id={} query_id={} subject_id={} domain_id={} "
                        + "policy_version={} ir_hash={} ast_hash={} data_source_id={} "
                        + "engine_id={} estimated_cost={} "
                        + "row_count={} scanned_rows={} "
                        + "duration_ms={} cache_hit={}",
                query.request().requestId(),
                query.request().queryId(),
                query.request().subjectId(),
                query.request().domainId(),
                query.request().policyVersion(),
                query.request().irHash(),
                query.request().astHash(),
                summary.dataSourceId(),
                query.request().engineId(),
                query.request().estimatedCost(),
                summary.rowCount(),
                summary.scannedRows(),
                summary.durationMs(),
                cacheHit);
    }

    public void failure(VerifiedQuery query, QueryProxyException exception) {
        FailureDiagnostics diagnostics = diagnostics(exception);
        AUDIT.warn(
                "outcome=FAILED request_id={} query_id={} subject_id={} domain_id={} "
                        + "policy_version={} ir_hash={} "
                        + "ast_hash={} error_code={} "
                        + "engine_id={} estimated_cost={} cause_type={} sql_state={} "
                        + "vendor_code={}",
                query.request().requestId(),
                query.request().queryId(),
                query.request().subjectId(),
                query.request().domainId(),
                query.request().policyVersion(),
                query.request().irHash(),
                query.request().astHash(),
                exception.errorCode().name(),
                query.request().engineId(),
                query.request().estimatedCost(),
                diagnostics.causeType(),
                diagnostics.sqlState(),
                diagnostics.vendorCode());
    }

    public void cancellation(QueryCancellationRequest request, boolean cancelled) {
        AUDIT.info(
                "outcome={} request_id={} target_request_id={} query_id={} action=CANCEL",
                cancelled ? "CANCELLED" : "ALREADY_FINISHED",
                request.requestId(),
                request.targetRequestId(),
                request.queryId());
    }

    static FailureDiagnostics diagnostics(QueryProxyException exception) {
        Throwable cause = exception.getCause();
        while (cause != null) {
            if (cause instanceof SQLException sqlException) {
                return new FailureDiagnostics(
                        sqlException.getClass().getSimpleName(),
                        sqlException.getSQLState() == null ? "none" : sqlException.getSQLState(),
                        sqlException.getErrorCode());
            }
            cause = cause.getCause();
        }
        return new FailureDiagnostics("none", "none", 0);
    }

    record FailureDiagnostics(String causeType, String sqlState, int vendorCode) {}
}
