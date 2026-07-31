package com.huaweidb.queryproxy.execution;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class QueryResultCache {

    private final Cache<String, CachedExecution> cache;

    public QueryResultCache(QueryProxyProperties properties) {
        cache =
                Caffeine.newBuilder()
                        .expireAfterWrite(properties.cacheTtl().toMillis(), TimeUnit.MILLISECONDS)
                        .maximumSize(properties.cacheMaximumSize())
                        .build();
    }

    public Optional<CachedExecution> find(VerifiedQuery query) {
        return Optional.ofNullable(cache.getIfPresent(key(query)));
    }

    public void put(VerifiedQuery query, CachedExecution execution) {
        cache.put(key(query), execution);
    }

    private static String key(VerifiedQuery query) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            ExecuteApprovedQuery request = query.request();
            update(digest, request.subjectId());
            update(digest, request.authorizationScopeHash());
            update(digest, request.domainId());
            update(digest, request.engineId());
            update(digest, request.semanticModelVersion());
            update(digest, request.policyVersion());
            update(digest, request.irHash());
            update(digest, query.queryFingerprint());
            update(digest, Long.toString(request.maxRows()));
            request.maskedOutputIds().stream().sorted().forEach(value -> update(digest, value));
            for (ExecuteApprovedQuery.QueryParameter parameter : request.parameters()) {
                update(digest, Integer.toString(parameter.index()));
                update(digest, parameter.dataType().name());
                update(digest, parameter.value());
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(-1).array());
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    public record CachedExecution(
            QueryResult result, ApprovedQueryResult.ExecutionSummary summary) {

        public CachedExecution forQuery(String queryId) {
            if (result.queryId().equals(queryId)) {
                return this;
            }
            return new CachedExecution(
                    new QueryResult(
                            result.contractVersion(),
                            queryId,
                            result.generatedAt(),
                            result.presentation(),
                            result.summary(),
                            result.columns(),
                            result.rows()),
                    summary);
        }
    }
}
