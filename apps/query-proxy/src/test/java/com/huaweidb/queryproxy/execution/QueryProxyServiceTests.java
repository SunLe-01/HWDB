package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryProxyServiceTests {

    @Test
    void cacheHitDoesNotConsumeEngineCostBudget() {
        var properties = QueryProxyFixtures.properties(10, 2, 150_000);
        QueryAdmissionController admission =
                new QueryAdmissionController(
                        properties, Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        QueryResultCache cache = new QueryResultCache(properties);
        ApprovedQueryExecutor executor = mock(ApprovedQueryExecutor.class);
        QueryExecutionAuditLogger audit = mock(QueryExecutionAuditLogger.class);
        QueryProxyOperationalMetrics metrics = mock(QueryProxyOperationalMetrics.class);
        QueryProxyService service =
                new QueryProxyService(admission, cache, executor, audit, metrics);
        var request = QueryProxyFixtures.approvedRequest();
        VerifiedQuery query = new VerifiedQuery(request, request.sql(), request.astHash());
        when(executor.execute(query)).thenReturn(execution(request.queryId()));

        ApprovedQueryResult first = service.execute(query);
        ApprovedQueryResult second = service.execute(query);

        assertThat(first.cacheHit()).isFalse();
        assertThat(second.cacheHit()).isTrue();
        assertThat(second.result().queryId()).isEqualTo(request.queryId());
        verify(executor).execute(query);
    }

    private static QueryResultCache.CachedExecution execution(String queryId) {
        QueryResult result =
                new QueryResult(
                        ContractVersions.V1,
                        queryId,
                        Instant.EPOCH,
                        QueryResult.Presentation.TABLE,
                        null,
                        List.of(),
                        List.of());
        return new QueryResultCache.CachedExecution(
                result, new ApprovedQueryResult.ExecutionSummary("test-mysql", 0, 1, null, false));
    }
}
