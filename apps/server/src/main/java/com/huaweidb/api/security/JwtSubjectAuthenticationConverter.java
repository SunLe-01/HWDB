package com.huaweidb.api.security;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.identity.IdentityProvider;
import com.huaweidb.identity.oidc.EnterpriseOidcIdentityMapper;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

final class JwtSubjectAuthenticationConverter
        implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String TOKEN_VERSION_CLAIM = "token_version";

    private final IdentityProvider identityProvider;
    private final EnterpriseOidcIdentityMapper enterpriseIdentityMapper;
    private final HuaweiDbProperties properties;
    private final AuditRecorder auditRecorder;

    JwtSubjectAuthenticationConverter(
            IdentityProvider identityProvider, AuditRecorder auditRecorder) {
        this(identityProvider, null, null, auditRecorder);
    }

    JwtSubjectAuthenticationConverter(
            IdentityProvider identityProvider,
            EnterpriseOidcIdentityMapper enterpriseIdentityMapper,
            HuaweiDbProperties properties,
            AuditRecorder auditRecorder) {
        this.identityProvider = identityProvider;
        this.enterpriseIdentityMapper = enterpriseIdentityMapper;
        this.properties = properties;
        this.auditRecorder = auditRecorder;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        AuthenticatedIdentity identity;
        boolean enterprise = isEnterprise(jwt);
        try {
            identity = enterprise ? enterpriseIdentityMapper.map(jwt) : localIdentity(jwt);
        } catch (AuthenticationRejectedException exception) {
            throw new BadCredentialsException("Subject is inactive or unknown", exception);
        }
        List<SimpleGrantedAuthority> authorities =
                identity.subjectContext().roles().stream()
                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                        .toList();
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.AUTHENTICATION,
                        identity.subjectContext().subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "access_token",
                        enterprise ? "oidc-jwt" : "local-jwt",
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "reason_code",
                                        enterprise
                                                ? "OIDC_ACCESS_TOKEN_ACCEPTED"
                                                : "LOCAL_ACCESS_TOKEN_ACCEPTED"))));
        return new SubjectAuthenticationToken(identity.subjectContext(), authorities);
    }

    private AuthenticatedIdentity localIdentity(Jwt jwt) {
        Object claim = jwt.getClaim(TOKEN_VERSION_CLAIM);
        if (!(claim instanceof Number tokenVersion)) {
            throw new BadCredentialsException("Required token version is missing");
        }
        AuthenticatedIdentity identity = identityProvider.resolveActiveIdentity(jwt.getSubject());
        if (tokenVersion.longValue() != identity.tokenVersion()) {
            throw new BadCredentialsException("Token version was revoked");
        }
        return identity;
    }

    private boolean isEnterprise(Jwt jwt) {
        if (properties == null) {
            return false;
        }
        return switch (properties.identity().providerMode()) {
            case LOCAL -> false;
            case OIDC -> true;
            case DUAL ->
                    properties.identity().oidc().issuerUri().equals(jwt.getIssuer().toString());
        };
    }
}
