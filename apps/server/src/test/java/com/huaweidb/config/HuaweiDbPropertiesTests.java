package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.ObjectMapper;

class HuaweiDbPropertiesTests {

    private static final String WEAK_SECRET = "replace-with-secret-reference";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(PropertiesConfiguration.class)
                    .withPropertyValues(validProperties());

    @Test
    void bindsValidatedTestConfiguration() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    HuaweiDbProperties properties = context.getBean(HuaweiDbProperties.class);
                    assertThat(properties.environment())
                            .isEqualTo(HuaweiDbProperties.RuntimeEnvironment.TEST);
                });
    }

    @Test
    void failsClosedForWeakSecretWithoutEchoingIt() {
        contextRunner
                .withPropertyValues("huaweidb.security.jwt-signing-key=" + WEAK_SECRET)
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure().toString())
                                    .doesNotContain(WEAK_SECRET);
                        });
    }

    @Test
    void failsClosedWhenRequiredConfigurationIsMissing() {
        ApplicationContextRunner missingConfiguration =
                new ApplicationContextRunner()
                        .withUserConfiguration(PropertiesConfiguration.class)
                        .withPropertyValues(
                                Stream.of(validProperties())
                                        .filter(value -> !value.startsWith("huaweidb.llm.model="))
                                        .toArray(String[]::new));

        missingConfiguration.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsStagingDebugMode() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=staging",
                        "huaweidb.environment=staging",
                        "huaweidb.metadata-database.url=jdbc:postgresql://db/metadata",
                        "huaweidb.audit-database.url=jdbc:postgresql://db/audit",
                        "huaweidb.redis.url=rediss://redis:6379/0",
                        "huaweidb.query-proxy.endpoint=https://query-proxy:8081",
                        "debug=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void acceptsInternalHttpModelEndpointOnlyOutsideStaging() {
        contextRunner
                .withPropertyValues("huaweidb.llm.base-url=http://model-stub:8082/v1")
                .run(context -> assertThat(context).hasNotFailed());

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=staging",
                        "huaweidb.environment=staging",
                        "huaweidb.metadata-database.url=jdbc:postgresql://db/metadata",
                        "huaweidb.audit-database.url=jdbc:postgresql://db/audit",
                        "huaweidb.redis.url=rediss://redis:6379/0",
                        "huaweidb.llm.base-url=http://model-stub:8082/v1",
                        "huaweidb.query-proxy.endpoint=https://query-proxy:8081",
                        "huaweidb.identity.local-login-enabled=false",
                        "debug=false")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void acceptsExplicitOidcModeAndRejectsUnboundedTokenLifetime() {
        contextRunner
                .withPropertyValues(
                        "huaweidb.identity.provider-mode=oidc",
                        "huaweidb.identity.local-login-enabled=false",
                        "huaweidb.identity.oidc.issuer-uri=https://iam.test.invalid",
                        "huaweidb.identity.oidc.jwk-set-uri=https://iam.test.invalid/jwks",
                        "huaweidb.identity.oidc.audience=huaweidb-api")
                .run(context -> assertThat(context).hasNotFailed());

        contextRunner
                .withPropertyValues(
                        "huaweidb.identity.provider-mode=oidc",
                        "huaweidb.identity.local-login-enabled=false",
                        "huaweidb.identity.oidc.maximum-token-lifetime=2h")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void requiresAnUnexpiredDeadlineForDualMode() {
        contextRunner
                .withPropertyValues(
                        "huaweidb.identity.provider-mode=dual",
                        "huaweidb.identity.local-login-enabled=false",
                        "huaweidb.identity.dual-mode-deadline=2099-01-01T00:00:00Z",
                        "huaweidb.identity.oidc.issuer-uri=https://iam.test.invalid",
                        "huaweidb.identity.oidc.jwk-set-uri=https://iam.test.invalid/jwks",
                        "huaweidb.identity.oidc.audience=huaweidb-api")
                .run(context -> assertThat(context).hasNotFailed());

        contextRunner
                .withPropertyValues(
                        "huaweidb.identity.provider-mode=dual",
                        "huaweidb.identity.local-login-enabled=false",
                        "huaweidb.identity.dual-mode-deadline=2000-01-01T00:00:00Z")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void serializesConfigurationWithoutSecrets() {
        contextRunner.run(
                context -> {
                    String json =
                            new ObjectMapper()
                                    .writeValueAsString(context.getBean(HuaweiDbProperties.class));
                    assertThat(json)
                            .contains("[REDACTED]")
                            .doesNotContain(
                                    "test-only-Metadata-7fQ2kP9x",
                                    "test-only-LlmKey-8wR2mN7q",
                                    "test-only-Jwt-4nR8xP2vM7kQ9sT6Aa");
                });
    }

    private static String[] validProperties() {
        return new String[] {
            "spring.profiles.active=test",
            "debug=false",
            "huaweidb.environment=test",
            "huaweidb.metadata-database.url=jdbc:h2:mem:metadata",
            "huaweidb.metadata-database.username=test_metadata",
            "huaweidb.metadata-database.password=test-only-Metadata-7fQ2kP9x",
            "huaweidb.metadata-database.connection-timeout=5s",
            "huaweidb.audit-database.url=jdbc:h2:mem:audit",
            "huaweidb.audit-database.username=test_audit",
            "huaweidb.audit-database.password=test-only-Audit-9xK4mQ8v",
            "huaweidb.audit-database.connection-timeout=5s",
            "huaweidb.redis.url=redis://127.0.0.1:6379/15",
            "huaweidb.redis.password=test-only-Redis-3rT8vW2n",
            "huaweidb.redis.timeout=2s",
            "huaweidb.llm.base-url=https://model.test.invalid/v1",
            "huaweidb.llm.api-key=test-only-LlmKey-8wR2mN7q",
            "huaweidb.llm.model=test-model",
            "huaweidb.llm.connect-timeout=5s",
            "huaweidb.llm.read-timeout=30s",
            "huaweidb.security.jwt-signing-key=test-only-Jwt-4nR8xP2vM7kQ9sT6Aa",
            "huaweidb.security.service-signing-key=test-only-Service-7mQ2xR9vK4nT8pW5",
            "huaweidb.security.jwt-issuer=huaweidb-test",
            "huaweidb.security.jwt-audience=huaweidb-api-test",
            "huaweidb.security.access-token-ttl=15m",
            "huaweidb.security.refresh-token-ttl=7d",
            "huaweidb.security.clock-skew=30s",
            "huaweidb.identity.provider-mode=local",
            "huaweidb.identity.local-login-enabled=true",
            "huaweidb.identity.east-analyst-password=test-East-Analyst-7mQ2xR9v",
            "huaweidb.identity.south-manager-password=test-South-Manager-4nR8xP2v",
            "huaweidb.identity.data-admin-password=test-Data-Admin-9sT6Aa3k",
            "huaweidb.identity.oidc.issuer-uri=https://disabled.invalid",
            "huaweidb.identity.oidc.jwk-set-uri=https://disabled.invalid/jwks",
            "huaweidb.identity.oidc.audience=disabled",
            "huaweidb.identity.oidc.subject-prefix=oidc-",
            "huaweidb.identity.oidc.subject-claim=sub",
            "huaweidb.identity.oidc.organization-claim=organization_id",
            "huaweidb.identity.oidc.roles-claim=roles",
            "huaweidb.identity.oidc.authorization-version-claim=authorization_version",
            "huaweidb.identity.oidc.token-version-claim=token_version",
            "huaweidb.identity.oidc.role-mappings.disabled=DISABLED",
            "huaweidb.identity.oidc.attribute-claim-mappings.region=region",
            "huaweidb.identity.oidc.maximum-token-lifetime=15m",
            "huaweidb.identity.oidc.accepted-token-types=at+jwt,JWT",
            "huaweidb.policy.active-set-code=local-default",
            "huaweidb.policy.cache-maximum-size=1000",
            "huaweidb.policy.cache-ttl=5m",
            "huaweidb.query-proxy.endpoint=http://127.0.0.1:8081",
            "huaweidb.query-proxy.service-identity=huaweidb-server",
            "huaweidb.query-proxy.default-engine-id=mysql-primary",
            "huaweidb.query-proxy.domain-engine-routes.retail_sales=mysql-primary",
            "huaweidb.query-proxy.connect-timeout=2s",
            "huaweidb.query-proxy.read-timeout=30s",
            "huaweidb.query-proxy.request-ttl=60s"
        };
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(HuaweiDbProperties.class)
    @Import(RuntimeProfileGuard.class)
    static class PropertiesConfiguration {}
}
