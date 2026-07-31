package com.huaweidb.queryproxy.execution;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class QueryAdmissionController {

    private final QueryProxyProperties properties;
    private final Clock clock;
    private final Cache<String, RateWindow> rateWindows;
    private final Cache<String, CostWindow> costWindows;
    private final Cache<String, Semaphore> subjectSemaphores;

    @Autowired
    public QueryAdmissionController(QueryProxyProperties properties) {
        this(properties, Clock.systemUTC());
    }

    QueryAdmissionController(QueryProxyProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        rateWindows =
                Caffeine.newBuilder()
                        .expireAfterAccess(2, TimeUnit.MINUTES)
                        .maximumSize(100_000)
                        .build();
        costWindows =
                Caffeine.newBuilder()
                        .expireAfterAccess(2, TimeUnit.MINUTES)
                        .maximumSize(100_000)
                        .build();
        subjectSemaphores =
                Caffeine.newBuilder()
                        .expireAfterAccess(10, TimeUnit.MINUTES)
                        .maximumSize(100_000)
                        .build();
    }

    public Permit acquire(VerifiedQuery query) {
        String rateKey =
                query.request().subjectId()
                        + "\u0000"
                        + query.request().domainId()
                        + "\u0000"
                        + query.queryFingerprint();
        Instant minute = Instant.now(clock).truncatedTo(ChronoUnit.MINUTES);
        RateWindow window =
                rateWindows.get(rateKey, ignored -> new RateWindow(minute.toEpochMilli()));
        if (!window.tryAcquire(minute.toEpochMilli(), properties.queriesPerMinute())) {
            throw limited();
        }
        Semaphore semaphore =
                subjectSemaphores.get(
                        query.request().subjectId(),
                        ignored -> new Semaphore(properties.maximumConcurrentPerSubject(), true));
        try {
            if (!semaphore.tryAcquire(
                    properties.queueAcquireTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
                throw limited();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw limited();
        }
        return semaphore::release;
    }

    /** Charges estimated scan cost only when a cache miss will reach an analytical engine. */
    public void acquireExecutionCost(VerifiedQuery query) {
        QueryProxyProperties.EngineSettings engine = requireEngine(query);
        Instant minute = Instant.now(clock).truncatedTo(ChronoUnit.MINUTES);
        String costKey = query.request().subjectId() + "\u0000" + engine.engineId();
        CostWindow costWindow =
                costWindows.get(costKey, ignored -> new CostWindow(minute.toEpochMilli()));
        long budget = Math.min(properties.maximumCostPerMinute(), engine.maximumCostPerMinute());
        if (!costWindow.tryAcquire(
                minute.toEpochMilli(), query.request().estimatedCost(), budget)) {
            throw new QueryProxyException(ErrorCode.QUERY_COST_LIMIT_EXCEEDED);
        }
    }

    private QueryProxyProperties.EngineSettings requireEngine(VerifiedQuery query) {
        return properties.configuredEngines().stream()
                .filter(value -> value.engineId().equals(query.request().engineId()))
                .findFirst()
                .orElseThrow(() -> new QueryProxyException(ErrorCode.QUERY_ENGINE_UNAVAILABLE));
    }

    private static QueryProxyException limited() {
        return new QueryProxyException(ErrorCode.QUERY_RATE_LIMITED);
    }

    public interface Permit extends AutoCloseable {

        @Override
        void close();
    }

    private static final class RateWindow {

        private long minuteEpochMillis;
        private int count;

        private RateWindow(long minuteEpochMillis) {
            this.minuteEpochMillis = minuteEpochMillis;
        }

        private synchronized boolean tryAcquire(long currentMinute, int limit) {
            if (minuteEpochMillis != currentMinute) {
                minuteEpochMillis = currentMinute;
                count = 0;
            }
            if (count >= limit) {
                return false;
            }
            count++;
            return true;
        }
    }

    private static final class CostWindow {

        private long minuteEpochMillis;
        private long consumed;

        private CostWindow(long minuteEpochMillis) {
            this.minuteEpochMillis = minuteEpochMillis;
        }

        private synchronized boolean tryAcquire(long currentMinute, long cost, long limit) {
            if (minuteEpochMillis != currentMinute) {
                minuteEpochMillis = currentMinute;
                consumed = 0;
            }
            if (cost > limit - consumed) {
                return false;
            }
            consumed += cost;
            return true;
        }
    }
}
