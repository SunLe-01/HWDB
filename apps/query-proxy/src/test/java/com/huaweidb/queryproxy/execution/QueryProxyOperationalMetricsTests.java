package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class QueryProxyOperationalMetricsTests {

    @Test
    void recordsSuccessFailureRowsAndCacheWithoutIdentifiers() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        QueryProxyOperationalMetrics metrics = new QueryProxyOperationalMetrics(registry);
        var request = QueryProxyFixtures.approvedRequest();
        VerifiedQuery query = new VerifiedQuery(request, request.sql(), request.astHash());

        metrics.success(
                query,
                new ApprovedQueryResult.ExecutionSummary("test-mysql", 12, 20, 100L, false),
                true,
                TimeUnit.MILLISECONDS.toNanos(25));
        metrics.failure(query, ErrorCode.QUERY_TIMEOUT, TimeUnit.MILLISECONDS.toNanos(30));

        assertThat(
                        registry.get("huaweidb.query.proxy.duration")
                                .tags(
                                        "outcome",
                                        "SUCCESS",
                                        "cache_hit",
                                        "true",
                                        "engine_id",
                                        "mysql-primary")
                                .timer()
                                .count())
                .isEqualTo(1);
        assertThat(registry.get("huaweidb.query.proxy.rows").summary().totalAmount()).isEqualTo(12);
        assertThat(
                        registry.get("huaweidb.query.proxy.duration")
                                .tags(
                                        "outcome",
                                        "QUERY_TIMEOUT",
                                        "cache_hit",
                                        "false",
                                        "engine_id",
                                        "mysql-primary")
                                .timer()
                                .count())
                .isEqualTo(1);
    }
}
