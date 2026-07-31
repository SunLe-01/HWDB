package com.huaweidb.api.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.JwtKeyMaterial;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.huaweidb.identity.AuthenticationCredential;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.identity.IdentityProvider;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "debug=false")
@ActiveProfiles("test")
class JwtSecurityTests {

    @Autowired private JwtDecoder decoder;
    @Autowired private HuaweiDbProperties properties;

    @Test
    void rejectsExpiredWrongIssuerAudienceTypeAndAlgorithm() {
        Instant now = Instant.now();
        assertRejected(
                token(
                        properties.security().jwtIssuer(),
                        properties.security().jwtAudience(),
                        "at+jwt",
                        now.minusSeconds(300),
                        now.minusSeconds(180),
                        MacAlgorithm.HS256));
        assertRejected(
                token(
                        "wrong-issuer",
                        properties.security().jwtAudience(),
                        "at+jwt",
                        now,
                        now.plusSeconds(300),
                        MacAlgorithm.HS256));
        assertRejected(
                token(
                        properties.security().jwtIssuer(),
                        "wrong-audience",
                        "at+jwt",
                        now,
                        now.plusSeconds(300),
                        MacAlgorithm.HS256));
        assertRejected(
                token(
                        properties.security().jwtIssuer(),
                        properties.security().jwtAudience(),
                        "refresh+jwt",
                        now,
                        now.plusSeconds(300),
                        MacAlgorithm.HS256));
        assertRejected(
                token(
                        properties.security().jwtIssuer(),
                        properties.security().jwtAudience(),
                        "at+jwt",
                        now,
                        now.plusSeconds(300),
                        MacAlgorithm.HS512));
    }

    @Test
    void rejectsRevokedVersionAndInactiveSubjectBeforeCreatingAuthentication() {
        SubjectContext subject =
                new SubjectContext(
                        ContractVersions.V1,
                        "subject-1",
                        SubjectContext.SubjectType.USER,
                        "org-1",
                        List.of("SALES_ANALYST"),
                        List.of(),
                        1L);
        IdentityProvider versionTwoProvider =
                providerReturning(new AuthenticatedIdentity(subject, 2));
        JwtSubjectAuthenticationConverter versionConverter =
                new JwtSubjectAuthenticationConverter(
                        versionTwoProvider,
                        ignored -> {
                            throw new AssertionError(
                                    "Rejected tokens must not be audited as success");
                        });

        assertThatThrownBy(() -> versionConverter.convert(jwt(1)))
                .isInstanceOf(BadCredentialsException.class);

        IdentityProvider inactiveProvider =
                new IdentityProvider() {
                    @Override
                    public AuthenticatedIdentity authenticate(AuthenticationCredential credential) {
                        throw new AuthenticationRejectedException();
                    }

                    @Override
                    public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
                        throw new AuthenticationRejectedException();
                    }
                };
        JwtSubjectAuthenticationConverter inactiveConverter =
                new JwtSubjectAuthenticationConverter(
                        inactiveProvider,
                        ignored -> {
                            throw new AssertionError(
                                    "Inactive subjects must not be audited as success");
                        });
        assertThatThrownBy(() -> inactiveConverter.convert(jwt(1)))
                .isInstanceOf(BadCredentialsException.class);
    }

    private String token(
            String issuer,
            String audience,
            String type,
            Instant issuedAt,
            Instant expiresAt,
            MacAlgorithm algorithm) {
        NimbusJwtEncoder encoder;
        if (MacAlgorithm.HS512.equals(algorithm)) {
            byte[] key = new byte[64];
            java.util.Arrays.fill(key, (byte) 7);
            encoder =
                    new NimbusJwtEncoder(
                            new ImmutableSecret<>(new SecretKeySpec(key, "HmacSHA512")));
        } else {
            encoder =
                    new NimbusJwtEncoder(
                            new ImmutableSecret<>(
                                    JwtKeyMaterial.hmacSha256Key(
                                            properties.security().jwtSigningKey())));
        }
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(issuer)
                        .audience(List.of(audience))
                        .issuedAt(issuedAt)
                        .expiresAt(expiresAt)
                        .subject("usr-east-analyst")
                        .claim("token_version", 1)
                        .build();
        return encoder.encode(
                        JwtEncoderParameters.from(
                                JwsHeader.with(algorithm).type(type).build(), claims))
                .getTokenValue();
    }

    private void assertRejected(String token) {
        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOfAny(JwtValidationException.class, RuntimeException.class);
    }

    private static Jwt jwt(long tokenVersion) {
        Instant now = Instant.now();
        return new Jwt(
                "[REDACTED]",
                now,
                now.plusSeconds(300),
                Map.of("alg", "HS256", "typ", "at+jwt"),
                Map.of("sub", "subject-1", "token_version", tokenVersion));
    }

    private static IdentityProvider providerReturning(AuthenticatedIdentity identity) {
        return new IdentityProvider() {
            @Override
            public AuthenticatedIdentity authenticate(AuthenticationCredential credential) {
                return identity;
            }

            @Override
            public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
                return identity;
            }
        };
    }
}
