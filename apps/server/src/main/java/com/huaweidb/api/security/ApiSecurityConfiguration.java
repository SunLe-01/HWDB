package com.huaweidb.api.security;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.JwtKeyMaterial;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.identity.IdentityProvider;
import com.huaweidb.identity.oidc.EnterpriseOidcIdentityMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.crypto.SecretKey;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class ApiSecurityConfiguration {

    @Bean
    JwtDecoder jwtDecoder(HuaweiDbProperties properties) {
        return switch (properties.identity().providerMode()) {
            case LOCAL -> localJwtDecoder(properties);
            case OIDC -> enterpriseJwtDecoder(properties);
            case DUAL ->
                    new IssuerRoutingJwtDecoder(
                            Map.of(
                                    properties.security().jwtIssuer(), localJwtDecoder(properties),
                                    properties.identity().oidc().issuerUri(),
                                            enterpriseJwtDecoder(properties)),
                            Map.of(
                                    properties.security().jwtIssuer(),
                                    properties.identity().dualModeDeadline()),
                            java.time.Clock.systemUTC());
        };
    }

    private static JwtDecoder localJwtDecoder(HuaweiDbProperties properties) {
        HuaweiDbProperties.SecuritySettings settings = properties.security();
        SecretKey key = JwtKeyMaterial.hmacSha256Key(settings.jwtSigningKey());
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator timestampValidator = new JwtTimestampValidator(settings.clockSkew());
        OAuth2TokenValidator<Jwt> validator =
                new DelegatingOAuth2TokenValidator<>(
                        timestampValidator,
                        new JwtIssuerValidator(settings.jwtIssuer()),
                        new JwtAudienceValidator(settings.jwtAudience()),
                        new JwtTypeValidator());
        decoder.setJwtValidator(validator);
        return decoder;
    }

    private static JwtDecoder enterpriseJwtDecoder(HuaweiDbProperties properties) {
        HuaweiDbProperties.SecuritySettings security = properties.security();
        HuaweiDbProperties.OidcSettings settings = properties.identity().oidc();
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withJwkSetUri(settings.jwkSetUri())
                        .validateType(false)
                        .jwsAlgorithm(SignatureAlgorithm.RS256)
                        .build();
        JwtTimestampValidator timestampValidator = new JwtTimestampValidator(security.clockSkew());
        OAuth2TokenValidator<Jwt> validator =
                new DelegatingOAuth2TokenValidator<>(
                        timestampValidator,
                        new JwtIssuerValidator(settings.issuerUri()),
                        new JwtAudienceValidator(settings.audience()),
                        new JwtTypeValidator(Set.copyOf(settings.acceptedTokenTypes())),
                        new JwtTokenLifetimeValidator(settings.maximumTokenLifetime()));
        decoder.setJwtValidator(validator);
        return decoder;
    }

    @Bean
    SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http,
            JwtDecoder jwtDecoder,
            IdentityProvider identityProvider,
            EnterpriseOidcIdentityMapper enterpriseIdentityMapper,
            HuaweiDbProperties properties,
            AuditRecorder auditRecorder,
            SecurityProblemWriter problemWriter)
            throws Exception {
        JwtSubjectAuthenticationConverter converter =
                new JwtSubjectAuthenticationConverter(
                        identityProvider, enterpriseIdentityMapper, properties, auditRecorder);
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        requests ->
                                requests.requestMatchers(
                                                "/healthz",
                                                "/api/v1/status",
                                                "/actuator/health",
                                                "/auth/dev/session",
                                                "/api/v1/auth/refresh")
                                        .permitAll()
                                        .requestMatchers("/actuator/prometheus")
                                        .hasRole("DATA_ADMIN")
                                        .requestMatchers("/api/v1/identity/revocations")
                                        .hasRole("DATA_ADMIN")
                                        .anyRequest()
                                        .authenticated())
                .oauth2ResourceServer(
                        resourceServer ->
                                resourceServer
                                        .jwt(
                                                jwt ->
                                                        jwt.decoder(jwtDecoder)
                                                                .jwtAuthenticationConverter(
                                                                        converter))
                                        .authenticationEntryPoint(
                                                (request, response, ignored) ->
                                                        authenticationFailure(
                                                                request,
                                                                response,
                                                                auditRecorder,
                                                                problemWriter)))
                .exceptionHandling(
                        exceptions ->
                                exceptions.accessDeniedHandler(
                                        (request, response, ignored) -> {
                                            try {
                                                auditRecorder.record(deniedAuthorization(request));
                                                problemWriter.write(
                                                        request,
                                                        response,
                                                        ErrorCode.AUTHORIZATION_DENIED,
                                                        HttpStatus.FORBIDDEN);
                                            } catch (RuntimeException auditFailure) {
                                                problemWriter.write(
                                                        request,
                                                        response,
                                                        ErrorCode.INTERNAL_ERROR,
                                                        HttpStatus.INTERNAL_SERVER_ERROR);
                                            }
                                        }));
        return http.build();
    }

    private static void authenticationFailure(
            HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response,
            AuditRecorder auditRecorder,
            SecurityProblemWriter problemWriter)
            throws java.io.IOException {
        try {
            auditRecorder.record(
                    new AuditRecord(
                            AuditEvent.EventType.AUTHENTICATION,
                            null,
                            AuditEvent.Outcome.DENIED,
                            "access_token",
                            "jwt",
                            List.of(
                                    new AuditEvent.AuditAttribute(
                                            "reason_code", "ACCESS_TOKEN_REJECTED"))));
            problemWriter.write(
                    request, response, ErrorCode.AUTHENTICATION_FAILED, HttpStatus.UNAUTHORIZED);
        } catch (RuntimeException auditFailure) {
            problemWriter.write(
                    request, response, ErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    private static AuditRecord deniedAuthorization(HttpServletRequest request) {
        return new AuditRecord(
                AuditEvent.EventType.AUTHORIZATION,
                request.getUserPrincipal() == null ? null : request.getUserPrincipal().getName(),
                AuditEvent.Outcome.DENIED,
                "http_endpoint",
                boundedResourceId(request.getRequestURI()),
                List.of(new AuditEvent.AuditAttribute("reason_code", "HTTP_ACCESS_DENIED")));
    }

    private static String boundedResourceId(String value) {
        return value.length() <= 128 ? value : value.substring(0, 128);
    }
}
