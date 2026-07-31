package com.huaweidb.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class EnterpriseJwtValidatorsTests {

    @Test
    void acceptsConfiguredTypeAndBoundedLifetime() {
        Jwt token = token("at+jwt", Duration.ofMinutes(10));

        assertThat(new JwtTypeValidator(Set.of("at+jwt", "JWT")).validate(token).hasErrors())
                .isFalse();
        assertThat(
                        new JwtTokenLifetimeValidator(Duration.ofMinutes(15))
                                .validate(token)
                                .hasErrors())
                .isFalse();
    }

    @Test
    void rejectsUnexpectedTypeAndExcessiveLifetime() {
        Jwt token = token("refresh+jwt", Duration.ofMinutes(30));

        assertThat(new JwtTypeValidator(Set.of("at+jwt")).validate(token).hasErrors()).isTrue();
        assertThat(
                        new JwtTokenLifetimeValidator(Duration.ofMinutes(15))
                                .validate(token)
                                .hasErrors())
                .isTrue();
    }

    @Test
    void rejectsMissingTokenTimestamps() {
        Jwt token = mock(Jwt.class);
        when(token.getIssuedAt()).thenReturn(null);
        when(token.getExpiresAt()).thenReturn(null);

        assertThat(
                        new JwtTokenLifetimeValidator(Duration.ofMinutes(15))
                                .validate(token)
                                .hasErrors())
                .isTrue();
    }

    private static Jwt token(String type, Duration lifetime) {
        Instant now = Instant.now();
        return new Jwt(
                "[REDACTED]",
                now,
                now.plus(lifetime),
                Map.of("alg", "RS256", "typ", type),
                Map.of("sub", "subject-1"));
    }
}
