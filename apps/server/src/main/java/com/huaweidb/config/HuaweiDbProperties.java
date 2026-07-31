package com.huaweidb.config;

import com.huaweidb.config.security.SecretPolicy;
import com.huaweidb.config.security.SecretValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb")
public record HuaweiDbProperties(
        @NotNull RuntimeEnvironment environment,
        @Valid @NotNull DatabaseSettings metadataDatabase,
        @Valid @NotNull DatabaseSettings auditDatabase,
        @Valid @NotNull RedisSettings redis,
        @Valid @NotNull LlmSettings llm,
        @Valid @NotNull SecuritySettings security,
        @Valid @NotNull IdentitySettings identity,
        @Valid @NotNull PolicySettings policy,
        @Valid @NotNull QueryProxySettings queryProxy) {

    private static final Duration MINIMUM_TIMEOUT = Duration.ofMillis(100);
    private static final Duration MAXIMUM_TIMEOUT = Duration.ofMinutes(2);

    @AssertTrue(message = "configuration security policy rejected one or more values")
    public boolean isSecurityPolicyCompliant() {
        if (environment == null
                || metadataDatabase == null
                || auditDatabase == null
                || redis == null
                || llm == null
                || security == null
                || identity == null
                || policy == null
                || queryProxy == null) {
            return false;
        }

        return validDatabase(metadataDatabase)
                && validDatabase(auditDatabase)
                && validRedis(redis)
                && validLlm(llm)
                && validSecurity(security)
                && validIdentity(identity)
                && validPolicy(policy)
                && validQueryProxy(queryProxy);
    }

    private boolean validDatabase(DatabaseSettings settings) {
        String url = settings.url();
        boolean allowedProtocol = url != null && url.startsWith("jdbc:postgresql://");
        if (environment == RuntimeEnvironment.TEST) {
            allowedProtocol = allowedProtocol || (url != null && url.startsWith("jdbc:h2:mem:"));
        }
        return allowedProtocol
                && !containsEmbeddedCredential(url)
                && SecretPolicy.isStrong(settings.password(), 16)
                && validTimeout(settings.connectionTimeout());
    }

    private boolean validRedis(RedisSettings settings) {
        String url = settings.url();
        boolean allowedProtocol =
                url != null && (url.startsWith("redis://") || url.startsWith("rediss://"));
        return allowedProtocol
                && !containsEmbeddedCredential(url)
                && SecretPolicy.isStrong(settings.password(), 16)
                && validTimeout(settings.timeout());
    }

    private boolean validLlm(LlmSettings settings) {
        boolean requireTls = environment == RuntimeEnvironment.STAGING;
        return secureHttpUrl(settings.baseUrl(), requireTls)
                && SecretPolicy.isStrong(settings.apiKey(), 16)
                && validTimeout(settings.connectTimeout())
                && validTimeout(settings.readTimeout());
    }

    private boolean validSecurity(SecuritySettings settings) {
        return SecretPolicy.isStrong(settings.jwtSigningKey(), 32)
                && SecretPolicy.isStrong(settings.serviceSigningKey(), 32)
                && settings.accessTokenTtl() != null
                && settings.accessTokenTtl().compareTo(Duration.ofMinutes(1)) >= 0
                && settings.accessTokenTtl().compareTo(Duration.ofHours(1)) <= 0
                && settings.refreshTokenTtl() != null
                && settings.refreshTokenTtl().compareTo(Duration.ofHours(1)) >= 0
                && settings.refreshTokenTtl().compareTo(Duration.ofDays(30)) <= 0
                && settings.clockSkew() != null
                && !settings.clockSkew().isNegative()
                && settings.clockSkew().compareTo(Duration.ofMinutes(2)) <= 0;
    }

    private boolean validIdentity(IdentitySettings settings) {
        if (settings.providerMode() == null || settings.oidc() == null) {
            return false;
        }
        boolean validLocal =
                environment != RuntimeEnvironment.STAGING
                        && settings.localLoginEnabled()
                        && SecretPolicy.isStrong(settings.eastAnalystPassword(), 16)
                        && SecretPolicy.isStrong(settings.southManagerPassword(), 16)
                        && SecretPolicy.isStrong(settings.dataAdminPassword(), 16);
        boolean validOidc = !settings.localLoginEnabled() && validOidc(settings.oidc());
        return switch (settings.providerMode()) {
            case LOCAL -> validLocal;
            case OIDC -> validOidc;
            case DUAL -> validOidc && settings.dualModeDeadline() != null;
        };
    }

    private boolean validOidc(OidcSettings settings) {
        return secureHttpUrl(settings.issuerUri(), environment == RuntimeEnvironment.STAGING)
                && secureHttpUrl(settings.jwkSetUri(), environment == RuntimeEnvironment.STAGING)
                && settings.audience() != null
                && !settings.audience().isBlank()
                && settings.subjectPrefix() != null
                && settings.subjectPrefix().matches("^[A-Za-z0-9._-]{1,32}$")
                && validClaimName(settings.subjectClaim())
                && validClaimName(settings.organizationClaim())
                && validClaimName(settings.rolesClaim())
                && validClaimName(settings.authorizationVersionClaim())
                && validClaimName(settings.tokenVersionClaim())
                && settings.roleMappings() != null
                && !settings.roleMappings().isEmpty()
                && settings.attributeClaimMappings() != null
                && settings.maximumTokenLifetime() != null
                && settings.maximumTokenLifetime().compareTo(Duration.ofMinutes(1)) >= 0
                && settings.maximumTokenLifetime().compareTo(Duration.ofHours(1)) <= 0
                && settings.acceptedTokenTypes() != null
                && !settings.acceptedTokenTypes().isEmpty();
    }

    private static boolean validClaimName(String value) {
        return value != null && value.matches("^[A-Za-z][A-Za-z0-9_.-]{0,63}$");
    }

    private boolean validPolicy(PolicySettings settings) {
        return settings.cacheMaximumSize() >= 100
                && settings.cacheMaximumSize() <= 100_000
                && settings.cacheTtl() != null
                && settings.cacheTtl().compareTo(Duration.ofSeconds(1)) >= 0
                && settings.cacheTtl().compareTo(Duration.ofMinutes(30)) <= 0;
    }

    private boolean validQueryProxy(QueryProxySettings settings) {
        boolean requireTls = environment == RuntimeEnvironment.STAGING;
        return secureHttpUrl(settings.endpoint(), requireTls)
                && validTimeout(settings.connectTimeout())
                && validTimeout(settings.readTimeout())
                && settings.requestTtl() != null
                && settings.requestTtl().compareTo(Duration.ofSeconds(1)) >= 0
                && settings.requestTtl().compareTo(Duration.ofMinutes(2)) <= 0;
    }

    private static boolean validTimeout(Duration timeout) {
        return timeout != null
                && timeout.compareTo(MINIMUM_TIMEOUT) >= 0
                && timeout.compareTo(MAXIMUM_TIMEOUT) <= 0;
    }

    private static boolean secureHttpUrl(String value, boolean requireTls) {
        if (value == null) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            boolean allowedScheme = "https".equalsIgnoreCase(uri.getScheme());
            if (!requireTls) {
                allowedScheme = allowedScheme || "http".equalsIgnoreCase(uri.getScheme());
            }
            return allowedScheme && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean containsEmbeddedCredential(String value) {
        if (value == null) {
            return true;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("password=")
                || normalized.contains("pwd=")
                || normalized.matches(".*://[^/@]+:[^/@]+@.*");
    }

    public enum RuntimeEnvironment {
        DEV,
        TEST,
        STAGING
    }

    public record DatabaseSettings(
            @NotBlank String url,
            @NotBlank String username,
            @NotNull SecretValue password,
            @NotNull Duration connectionTimeout) {}

    public record RedisSettings(
            @NotBlank String url, @NotNull SecretValue password, @NotNull Duration timeout) {}

    public record LlmSettings(
            @NotBlank String baseUrl,
            @NotNull SecretValue apiKey,
            @NotBlank String model,
            @NotNull Duration connectTimeout,
            @NotNull Duration readTimeout) {}

    public record SecuritySettings(
            @NotNull SecretValue jwtSigningKey,
            @NotNull SecretValue serviceSigningKey,
            @NotBlank String jwtIssuer,
            @NotBlank String jwtAudience,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl,
            @NotNull Duration clockSkew) {}

    public record IdentitySettings(
            @NotNull IdentityProviderMode providerMode,
            boolean localLoginEnabled,
            Instant dualModeDeadline,
            @NotNull SecretValue eastAnalystPassword,
            @NotNull SecretValue southManagerPassword,
            @NotNull SecretValue dataAdminPassword,
            @NotNull @Valid OidcSettings oidc) {

        @ConstructorBinding
        public IdentitySettings {
            Objects.requireNonNull(providerMode, "providerMode");
        }

        public IdentitySettings(
                boolean localLoginEnabled,
                SecretValue eastAnalystPassword,
                SecretValue southManagerPassword,
                SecretValue dataAdminPassword) {
            this(
                    IdentityProviderMode.LOCAL,
                    localLoginEnabled,
                    null,
                    eastAnalystPassword,
                    southManagerPassword,
                    dataAdminPassword,
                    OidcSettings.disabled());
        }

        public boolean acceptsLocalTokens(Instant now) {
            return providerMode == IdentityProviderMode.LOCAL
                    || (providerMode == IdentityProviderMode.DUAL
                            && dualModeDeadline != null
                            && now.isBefore(dualModeDeadline));
        }
    }

    public enum IdentityProviderMode {
        LOCAL,
        OIDC,
        DUAL
    }

    public record OidcSettings(
            String issuerUri,
            String jwkSetUri,
            String audience,
            String subjectPrefix,
            String subjectClaim,
            String organizationClaim,
            String rolesClaim,
            String authorizationVersionClaim,
            String tokenVersionClaim,
            @NotNull Map<String, String> roleMappings,
            @NotNull Map<String, String> attributeClaimMappings,
            @NotNull Duration maximumTokenLifetime,
            @NotNull List<String> acceptedTokenTypes) {

        public OidcSettings {
            roleMappings = Map.copyOf(roleMappings);
            attributeClaimMappings = Map.copyOf(attributeClaimMappings);
            acceptedTokenTypes = List.copyOf(acceptedTokenTypes);
        }

        static OidcSettings disabled() {
            return new OidcSettings(
                    "https://disabled.invalid",
                    "https://disabled.invalid/jwks",
                    "disabled",
                    "oidc-",
                    "sub",
                    "organization_id",
                    "roles",
                    "authorization_version",
                    "token_version",
                    Map.of("disabled", "DISABLED"),
                    Map.of(),
                    Duration.ofMinutes(15),
                    List.of("at+jwt"));
        }
    }

    public record PolicySettings(
            @NotBlank String activeSetCode, long cacheMaximumSize, @NotNull Duration cacheTtl) {}

    public record QueryProxySettings(
            @NotBlank String endpoint,
            @NotBlank String serviceIdentity,
            @NotBlank String defaultEngineId,
            @NotNull Map<@NotBlank String, @NotBlank String> domainEngineRoutes,
            @NotNull Duration connectTimeout,
            @NotNull Duration readTimeout,
            @NotNull Duration requestTtl) {

        @ConstructorBinding
        public QueryProxySettings {
            domainEngineRoutes = Map.copyOf(domainEngineRoutes);
        }

        public QueryProxySettings(
                String endpoint,
                String serviceIdentity,
                Duration connectTimeout,
                Duration readTimeout,
                Duration requestTtl) {
            this(
                    endpoint,
                    serviceIdentity,
                    "mysql-primary",
                    Map.of(),
                    connectTimeout,
                    readTimeout,
                    requestTtl);
        }

        public String engineFor(String domainId) {
            return domainEngineRoutes.getOrDefault(domainId, defaultEngineId);
        }
    }
}
