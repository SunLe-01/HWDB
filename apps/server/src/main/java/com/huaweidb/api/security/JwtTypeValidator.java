package com.huaweidb.api.security;

import java.util.Set;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

final class JwtTypeValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_TYPE =
            new OAuth2Error("invalid_token", "Token type is not an access token", null);

    private final Set<String> acceptedTypes;

    JwtTypeValidator() {
        this(Set.of("at+jwt"));
    }

    JwtTypeValidator(Set<String> acceptedTypes) {
        this.acceptedTypes = Set.copyOf(acceptedTypes);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        return acceptedTypes.contains(token.getHeaders().get("typ"))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(INVALID_TYPE);
    }
}
