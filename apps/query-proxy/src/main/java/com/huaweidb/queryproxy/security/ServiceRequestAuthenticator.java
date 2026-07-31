package com.huaweidb.queryproxy.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ServiceRequestAuthenticator {

    private final QueryProxyProperties properties;
    private final Clock clock;
    private final Cache<String, Boolean> replayCache;

    @Autowired
    public ServiceRequestAuthenticator(QueryProxyProperties properties) {
        this(properties, Clock.systemUTC());
    }

    ServiceRequestAuthenticator(QueryProxyProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        replayCache =
                Caffeine.newBuilder()
                        .expireAfterWrite(
                                properties.signatureTolerance().multipliedBy(2).toMillis(),
                                TimeUnit.MILLISECONDS)
                        .maximumSize(100_000)
                        .build();
    }

    public Instant authenticate(
            String serviceIdentity, String timestampValue, String signature, byte[] requestBody) {
        if (timestampValue == null || signature == null || requestBody == null) {
            throw rejected();
        }
        try {
            if (!Objects.equals(serviceIdentity, properties.trustedServiceIdentity())) {
                throw rejected();
            }
            Instant timestamp = Instant.parse(timestampValue);
            Duration age = Duration.between(timestamp, Instant.now(clock)).abs();
            if (age.compareTo(properties.signatureTolerance()) > 0) {
                throw rejected();
            }
            boolean valid =
                    ServiceRequestSignature.verify(
                            properties
                                    .serviceSigningKey()
                                    .reveal()
                                    .getBytes(StandardCharsets.UTF_8),
                            serviceIdentity,
                            timestamp,
                            requestBody,
                            signature);
            if (!valid || replayCache.asMap().putIfAbsent(signature, Boolean.TRUE) != null) {
                throw rejected();
            }
            return timestamp;
        } catch (DateTimeParseException exception) {
            throw new QueryProxyException(ErrorCode.SERVICE_AUTHENTICATION_FAILED, exception);
        }
    }

    public void requireBoundLifetime(
            String serviceIdentity, Instant issuedAt, Instant expiresAt, Instant authenticatedAt) {
        Instant now = Instant.now(clock);
        if (!Objects.equals(serviceIdentity, properties.trustedServiceIdentity())
                || issuedAt == null
                || expiresAt == null
                || !issuedAt.equals(authenticatedAt)
                || expiresAt.isBefore(now)
                || Duration.between(issuedAt, expiresAt)
                                .compareTo(properties.maximumRequestLifetime())
                        > 0) {
            throw rejected();
        }
    }

    private static QueryProxyException rejected() {
        return new QueryProxyException(ErrorCode.SERVICE_AUTHENTICATION_FAILED);
    }
}
