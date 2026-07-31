package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

@Component
public class QueryProxyOperationalMetrics {

    private final MeterRegistry registry;

    QueryProxyOperationalMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void success(
            VerifiedQuery query,
            ApprovedQueryResult.ExecutionSummary summary,
            boolean cacheHit,
            long elapsedNanos) {
        timer("SUCCESS", Boolean.toString(cacheHit), query.request().engineId())
                .record(Duration.ofNanos(elapsedNanos));
        DistributionSummary.builder("huaweidb.query.proxy.estimated.cost")
                .tag("engine_id", query.request().engineId())
                .register(registry)
                .record(query.request().estimatedCost());
        DistributionSummary.builder("huaweidb.query.proxy.rows")
                .tag("engine_id", query.request().engineId())
                .register(registry)
                .record(summary.rowCount());
        if (summary.scannedRows() != null) {
            DistributionSummary.builder("huaweidb.query.proxy.scanned.rows")
                    .tag("engine_id", query.request().engineId())
                    .register(registry)
                    .record(summary.scannedRows());
        }
    }

    void failure(VerifiedQuery query, ErrorCode errorCode, long elapsedNanos) {
        timer(errorCode.name(), "false", query.request().engineId())
                .record(Duration.ofNanos(elapsedNanos));
    }

    private Timer timer(String outcome, String cacheHit, String engineId) {
        return Timer.builder("huaweidb.query.proxy.duration")
                .tag("outcome", outcome)
                .tag("cache_hit", cacheHit)
                .tag("engine_id", engineId)
                .publishPercentileHistogram()
                .register(registry);
    }
}
