package com.huaweidb.api.security;

import java.time.Duration;
import java.time.Instant;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

final class JwtTokenLifetimeValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_LIFETIME =
            new OAuth2Error("invalid_token", "Token lifetime exceeds policy", null);

    private final Duration maximumLifetime;

    JwtTokenLifetimeValidator(Duration maximumLifetime) {
        this.maximumLifetime = maximumLifetime;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        Instant issuedAt = token.getIssuedAt();
        Instant expiresAt = token.getExpiresAt();
        if (issuedAt == null || expiresAt == null) {
            return OAuth2TokenValidatorResult.failure(INVALID_LIFETIME);
        }
        if (!expiresAt.isAfter(issuedAt)
                || Duration.between(issuedAt, expiresAt).compareTo(maximumLifetime) > 0) {
            return OAuth2TokenValidatorResult.failure(INVALID_LIFETIME);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
