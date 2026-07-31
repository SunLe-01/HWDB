package com.huaweidb.identity.internal;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.JwtKeyMaterial;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

@Component
class JwtTokenIssuer {

    static final String TOKEN_VERSION_CLAIM = "token_version";
    static final String ACCESS_TOKEN_TYPE = "at+jwt";

    private final HuaweiDbProperties.SecuritySettings settings;
    private final JwtEncoder encoder;

    JwtTokenIssuer(HuaweiDbProperties properties) {
        this.settings = properties.security();
        this.encoder =
                new NimbusJwtEncoder(
                        new ImmutableSecret<>(
                                JwtKeyMaterial.hmacSha256Key(settings.jwtSigningKey())));
    }

    IssuedAccessToken issue(AuthenticatedIdentity identity, Instant issuedAt) {
        Instant expiresAt = issuedAt.plus(settings.accessTokenTtl());
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type(ACCESS_TOKEN_TYPE).build();
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(settings.jwtIssuer())
                        .audience(List.of(settings.jwtAudience()))
                        .issuedAt(issuedAt)
                        .notBefore(issuedAt)
                        .expiresAt(expiresAt)
                        .subject(identity.subjectContext().subjectId())
                        .id(UUID.randomUUID().toString())
                        .claim(TOKEN_VERSION_CLAIM, identity.tokenVersion())
                        .build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedAccessToken(token, expiresAt);
    }

    record IssuedAccessToken(String value, Instant expiresAt) {}
}
