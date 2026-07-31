package com.huaweidb.api.security;

import com.nimbusds.jwt.JWTParser;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

final class IssuerRoutingJwtDecoder implements JwtDecoder {

    private final Map<String, JwtDecoder> decoders;
    private final Map<String, Instant> issuerDeadlines;
    private final Clock clock;

    IssuerRoutingJwtDecoder(Map<String, JwtDecoder> decoders) {
        this(decoders, Map.of(), Clock.systemUTC());
    }

    IssuerRoutingJwtDecoder(
            Map<String, JwtDecoder> decoders, Map<String, Instant> issuerDeadlines, Clock clock) {
        this.decoders = Map.copyOf(decoders);
        this.issuerDeadlines = Map.copyOf(issuerDeadlines);
        this.clock = clock;
    }

    @Override
    public Jwt decode(String token) {
        try {
            String issuer = JWTParser.parse(token).getJWTClaimsSet().getIssuer();
            JwtDecoder decoder = decoders.get(issuer);
            if (decoder == null) {
                throw new BadJwtException("Token issuer is not trusted");
            }
            Instant deadline = issuerDeadlines.get(issuer);
            if (deadline != null && !clock.instant().isBefore(deadline)) {
                throw new BadJwtException("Token issuer migration window expired");
            }
            return decoder.decode(token);
        } catch (ParseException exception) {
            throw new BadJwtException("Token could not be parsed", exception);
        }
    }
}
