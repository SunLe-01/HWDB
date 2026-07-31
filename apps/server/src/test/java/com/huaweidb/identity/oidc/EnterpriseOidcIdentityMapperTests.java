package com.huaweidb.identity.oidc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.identity.AuthenticationRejectedException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class EnterpriseOidcIdentityMapperTests {

    private EnterpriseTokenRevocationRegistry revocations;
    private EnterpriseOidcIdentityMapper mapper;

    @BeforeEach
    void setUp() {
        revocations = new EnterpriseTokenRevocationRegistry();
        mapper = new EnterpriseOidcIdentityMapper(settings(), revocations);
    }

    @Test
    void mapsOnlyAllowlistedRolesOrganizationAndAttributes() {
        var identity = mapper.map(token("alice", List.of("ignored", "hdb_analyst"), 7, 3, "EAST"));

        assertThat(identity.subjectContext().subjectId()).isEqualTo("corp-alice");
        assertThat(identity.subjectContext().organizationId()).isEqualTo("org-retail");
        assertThat(identity.subjectContext().roles()).containsExactly("SALES_ANALYST");
        assertThat(identity.subjectContext().authorizationVersion()).isEqualTo(7);
        assertThat(identity.subjectContext().attributes())
                .extracting("name", "value")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("clearance", "INTERNAL"),
                        org.assertj.core.groups.Tuple.tuple("region", "EAST"));
        assertThat(identity.tokenVersion()).isEqualTo(3);
    }

    @Test
    void rejectsUnmappedRolesAndRevokedSubjectVersion() {
        assertThatThrownBy(() -> mapper.map(token("alice", List.of("ignored"), 7, 3, "EAST")))
                .isInstanceOf(AuthenticationRejectedException.class);

        revocations.requireMinimumTokenVersion("corp-alice", 4);

        assertThatThrownBy(() -> mapper.map(token("alice", List.of("hdb_analyst"), 7, 3, "EAST")))
                .isInstanceOf(AuthenticationRejectedException.class);
        assertThat(
                        mapper.map(token("alice", List.of("hdb_analyst"), 8, 4, "WEST"))
                                .subjectContext()
                                .attributes())
                .anyMatch(
                        attribute ->
                                attribute.name().equals("region")
                                        && attribute.value().equals("WEST"));
    }

    private static HuaweiDbProperties.OidcSettings settings() {
        return new HuaweiDbProperties.OidcSettings(
                "https://iam.test.invalid",
                "https://iam.test.invalid/jwks",
                "huaweidb-api",
                "corp-",
                "sub",
                "organization_id",
                "roles",
                "authorization_version",
                "token_version",
                Map.of("hdb_analyst", "SALES_ANALYST"),
                Map.of("region", "region", "clearance", "clearance"),
                Duration.ofMinutes(15),
                List.of("at+jwt"));
    }

    private static Jwt token(
            String subject,
            List<String> roles,
            long authorizationVersion,
            long tokenVersion,
            String region) {
        Instant now = Instant.now();
        return new Jwt(
                "[REDACTED]",
                now,
                now.plusSeconds(300),
                Map.of("alg", "RS256", "typ", "at+jwt"),
                Map.of(
                        "iss", "https://iam.test.invalid",
                        "sub", subject,
                        "jti", "token-" + tokenVersion,
                        "organization_id", "org-retail",
                        "roles", roles,
                        "authorization_version", authorizationVersion,
                        "token_version", tokenVersion,
                        "region", region,
                        "clearance", "INTERNAL"));
    }
}
