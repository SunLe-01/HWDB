package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class QueryProxyService {

    private final QueryAdmissionController admissionController;
    private final QueryResultCache resultCache;
    private final ApprovedQueryExecutor queryExecutor;
    private final QueryExecutionAuditLogger auditLogger;
    private final QueryProxyOperationalMetrics operationalMetrics;

    QueryProxyService(
            QueryAdmissionController admissionController,
            QueryResultCache resultCache,
            ApprovedQueryExecutor queryExecutor,
            QueryExecutionAuditLogger auditLogger,
            QueryProxyOperationalMetrics operationalMetrics) {
        this.admissionController = admissionController;
        this.resultCache = resultCache;
        this.queryExecutor = queryExecutor;
        this.auditLogger = auditLogger;
        this.operationalMetrics = operationalMetrics;
    }

    public ApprovedQueryResult execute(VerifiedQuery query) {
        long started = System.nanoTime();
        try (QueryAdmissionController.Permit ignored = admissionController.acquire(query)) {
            QueryResultCache.CachedExecution cached = resultCache.find(query).orElse(null);
            boolean cacheHit = cached != null;
            QueryResultCache.CachedExecution execution = cached;
            if (execution == null) {
                admissionController.acquireExecutionCost(query);
                execution = queryExecutor.execute(query);
                resultCache.put(query, execution);
            }
            execution = execution.forQuery(query.request().queryId());
            ApprovedQueryResult result =
                    new ApprovedQueryResult(
                            ContractVersions.V1,
                            query.request().requestId(),
                            query.request().queryId(),
                            Instant.now(),
                            execution.result(),
                            execution.summary(),
                            cacheHit);
            auditLogger.success(query, execution.summary(), cacheHit);
            operationalMetrics.success(
                    query, execution.summary(), cacheHit, Math.max(0, System.nanoTime() - started));
            return result;
        } catch (QueryProxyException exception) {
            auditLogger.failure(query, exception);
            operationalMetrics.failure(
                    query, exception.errorCode(), Math.max(0, System.nanoTime() - started));
            throw exception;
        }
    }
}
