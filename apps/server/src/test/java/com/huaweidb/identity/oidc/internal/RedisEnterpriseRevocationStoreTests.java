package com.huaweidb.identity.oidc.internal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.security.SecretValue;
import com.huaweidb.identity.AuthenticationRejectedException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class RedisEnterpriseRevocationStoreTests {

    private static final HuaweiDbProperties.RedisSettings UNAVAILABLE_REDIS =
            new HuaweiDbProperties.RedisSettings(
                    "redis://127.0.0.1:1/15",
                    new SecretValue("test-only-Redis-3rT8vW2n"),
                    Duration.ofMillis(100));

    @Test
    void constructionDoesNotConnectToRedis() {
        assertThatCode(
                        () ->
                                new RedisEnterpriseRevocationStore(
                                                UNAVAILABLE_REDIS, Duration.ofMinutes(30))
                                        .close())
                .doesNotThrowAnyException();
    }

    @Test
    void authenticationReadFailsClosedWhenRedisIsUnavailable() {
        RedisEnterpriseRevocationStore store =
                new RedisEnterpriseRevocationStore(UNAVAILABLE_REDIS, Duration.ofMinutes(30));

        try {
            assertThatThrownBy(() -> store.isTokenRevoked("token-1"))
                    .isInstanceOf(AuthenticationRejectedException.class)
                    .hasMessage("Authentication was rejected");
        } finally {
            store.close();
        }
    }
}
