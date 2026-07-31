package com.huaweidb.identity.oidc;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.huaweidb.identity.AuthenticationRejectedException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** Maps only explicitly configured enterprise claims into the stable HuaweiDB subject contract. */
@Component
public class EnterpriseOidcIdentityMapper {

    private final HuaweiDbProperties.OidcSettings settings;
    private final EnterpriseTokenRevocationRegistry revocations;

    @Autowired
    public EnterpriseOidcIdentityMapper(
            HuaweiDbProperties properties, EnterpriseTokenRevocationRegistry revocations) {
        this(properties.identity().oidc(), revocations);
    }

    EnterpriseOidcIdentityMapper(
            HuaweiDbProperties.OidcSettings settings,
            EnterpriseTokenRevocationRegistry revocations) {
        this.settings = settings;
        this.revocations = revocations;
    }

    public AuthenticatedIdentity map(Jwt token) {
        Objects.requireNonNull(token, "token");
        String externalSubject = stringClaim(token, settings.subjectClaim());
        String subjectId = settings.subjectPrefix() + externalSubject;
        String organizationId = stringClaim(token, settings.organizationClaim());
        long authorizationVersion =
                positiveNumberClaim(token, settings.authorizationVersionClaim());
        long tokenVersion = positiveNumberClaim(token, settings.tokenVersionClaim());
        revocations.assertActive(subjectId, token.getId(), tokenVersion, token.getExpiresAt());

        SubjectContext subject =
                new SubjectContext(
                        ContractVersions.V1,
                        subjectId,
                        SubjectContext.SubjectType.USER,
                        organizationId,
                        roles(token),
                        attributes(token),
                        authorizationVersion);
        return new AuthenticatedIdentity(subject, tokenVersion);
    }

    private List<String> roles(Jwt token) {
        Object claim = token.getClaims().get(settings.rolesClaim());
        if (!(claim instanceof List<?> values) || values.isEmpty() || values.size() > 64) {
            throw new AuthenticationRejectedException();
        }
        LinkedHashSet<String> mapped = new LinkedHashSet<>();
        for (Object value : values) {
            if (!(value instanceof String externalRole)) {
                throw new AuthenticationRejectedException();
            }
            String internalRole = settings.roleMappings().get(externalRole);
            if (internalRole != null) {
                mapped.add(internalRole);
            }
        }
        if (mapped.isEmpty()) {
            throw new AuthenticationRejectedException();
        }
        return List.copyOf(mapped);
    }

    private List<SubjectContext.SubjectAttribute> attributes(Jwt token) {
        List<SubjectContext.SubjectAttribute> attributes = new ArrayList<>();
        for (Map.Entry<String, String> mapping : settings.attributeClaimMappings().entrySet()) {
            attributes.add(
                    new SubjectContext.SubjectAttribute(
                            mapping.getKey(), stringClaim(token, mapping.getValue())));
        }
        attributes.sort(Comparator.comparing(SubjectContext.SubjectAttribute::name));
        return List.copyOf(attributes);
    }

    private static String stringClaim(Jwt token, String claimName) {
        Object value = token.getClaims().get(claimName);
        if (!(value instanceof String stringValue)
                || stringValue.isBlank()
                || stringValue.length() > 128) {
            throw new AuthenticationRejectedException();
        }
        return stringValue;
    }

    private static long positiveNumberClaim(Jwt token, String claimName) {
        Object value = token.getClaims().get(claimName);
        if (value instanceof Number number && number.longValue() > 0) {
            return number.longValue();
        }
        throw new AuthenticationRejectedException();
    }
}
