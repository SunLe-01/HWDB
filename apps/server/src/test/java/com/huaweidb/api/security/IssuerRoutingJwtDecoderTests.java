package com.huaweidb.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class IssuerRoutingJwtDecoderTests {

    private static final Instant NOW = Instant.parse("2026-07-29T08:00:00Z");

    @Test
    void rejectsLocalIssuerAfterDualModeDeadlineWithoutDecodingToken() {
        JwtDecoder local = mock(JwtDecoder.class);
        String token = token("local-issuer");
        IssuerRoutingJwtDecoder decoder =
                new IssuerRoutingJwtDecoder(
                        Map.of("local-issuer", local),
                        Map.of("local-issuer", NOW),
                        Clock.fixed(NOW, ZoneOffset.UTC));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(BadJwtException.class);
        verify(local, never()).decode(token);
    }

    @Test
    void routesEnterpriseIssuerDuringMigrationWindow() {
        JwtDecoder enterprise = mock(JwtDecoder.class);
        Jwt decoded = mock(Jwt.class);
        String token = token("enterprise-issuer");
        when(enterprise.decode(token)).thenReturn(decoded);
        IssuerRoutingJwtDecoder decoder =
                new IssuerRoutingJwtDecoder(
                        Map.of("enterprise-issuer", enterprise),
                        Map.of(),
                        Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(decoder.decode(token)).isSameAs(decoded);
    }

    private static String token(String issuer) {
        return new PlainJWT(new JWTClaimsSet.Builder().issuer(issuer).build()).serialize();
    }
}
