package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryResultCacheTests {

    @Test
    void reusesSemanticResultAcrossQueriesAndIsolatesAuthorizationAndEngine() {
        QueryResultCache cache = new QueryResultCache(QueryProxyFixtures.properties());
        ExecuteApprovedQuery request = QueryProxyFixtures.approvedRequest();
        VerifiedQuery first = new VerifiedQuery(request, request.sql(), request.astHash());
        QueryResultCache.CachedExecution execution = execution();
        cache.put(first, execution);

        assertThat(cache.find(first)).contains(execution);
        ExecuteApprovedQuery anotherQuery =
                copyWithContext(
                        request,
                        "subject-1",
                        request.authorizationScopeHash(),
                        "mysql-primary",
                        "query-2");
        assertThat(
                        cache.find(
                                new VerifiedQuery(
                                        anotherQuery, anotherQuery.sql(), anotherQuery.astHash())))
                .contains(execution);
        assertThat(execution.forQuery("query-2").result().queryId()).isEqualTo("query-2");
        ExecuteApprovedQuery otherSubject = copyWithSubject(request, "subject-2");
        assertThat(
                        cache.find(
                                new VerifiedQuery(
                                        otherSubject, otherSubject.sql(), otherSubject.astHash())))
                .isEmpty();
        ExecuteApprovedQuery otherScope =
                copyWithContext(request, "subject-1", "c".repeat(64), "mysql-primary", "query-1");
        assertThat(
                        cache.find(
                                new VerifiedQuery(
                                        otherScope, otherScope.sql(), otherScope.astHash())))
                .isEmpty();
        ExecuteApprovedQuery otherEngine =
                copyWithContext(request, "subject-1", "0".repeat(64), "trino-1", "query-1");
        assertThat(
                        cache.find(
                                new VerifiedQuery(
                                        otherEngine, otherEngine.sql(), otherEngine.astHash())))
                .isEmpty();
        assertThat(cache.find(new VerifiedQuery(request, request.sql(), "b".repeat(64)))).isEmpty();
    }

    private static QueryResultCache.CachedExecution execution() {
        QueryResult result =
                new QueryResult(
                        ContractVersions.V1,
                        "query-1",
                        Instant.EPOCH,
                        QueryResult.Presentation.TABLE,
                        null,
                        List.of(),
                        List.of());
        return new QueryResultCache.CachedExecution(
                result, new ApprovedQueryResult.ExecutionSummary("test-mysql", 0, 1, null, false));
    }

    private static ExecuteApprovedQuery copyWithSubject(
            ExecuteApprovedQuery source, String subject) {
        return copyWithContext(
                source,
                subject,
                source.authorizationScopeHash(),
                source.engineId(),
                source.queryId());
    }

    private static ExecuteApprovedQuery copyWithContext(
            ExecuteApprovedQuery source,
            String subject,
            String authorizationScopeHash,
            String engineId,
            String queryId) {
        return new ExecuteApprovedQuery(
                source.contractVersion(),
                source.requestId(),
                source.traceId(),
                queryId,
                source.serviceIdentity(),
                subject,
                authorizationScopeHash,
                source.domainId(),
                engineId,
                source.semanticModelVersion(),
                source.policyVersion(),
                source.irHash(),
                source.astHash(),
                source.sql(),
                source.parameters(),
                source.referencedTables(),
                source.referencedColumns(),
                source.allowedFunctions(),
                source.maskedOutputIds(),
                source.timeoutMs(),
                source.maxRows(),
                source.maxCost(),
                source.estimatedCost(),
                source.issuedAt(),
                source.expiresAt());
    }
}
