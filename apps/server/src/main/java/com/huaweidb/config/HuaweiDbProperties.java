package com.huaweidb.config;

import com.huaweidb.config.security.SecretPolicy;
import com.huaweidb.config.security.SecretValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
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
                || queryProxy == null) {
            return false;
        }

        return validDatabase(metadataDatabase)
                && validDatabase(auditDatabase)
                && validRedis(redis)
                && validLlm(llm)
                && validSecurity(security)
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
        return secureHttpUrl(settings.baseUrl(), true)
                && SecretPolicy.isStrong(settings.apiKey(), 16)
                && validTimeout(settings.connectTimeout())
                && validTimeout(settings.readTimeout());
    }

    private boolean validSecurity(SecuritySettings settings) {
        return SecretPolicy.isStrong(settings.jwtSigningKey(), 32)
                && SecretPolicy.isStrong(settings.serviceSigningKey(), 32);
    }

    private boolean validQueryProxy(QueryProxySettings settings) {
        boolean requireTls = environment == RuntimeEnvironment.STAGING;
        return secureHttpUrl(settings.endpoint(), requireTls)
                && validTimeout(settings.connectTimeout())
                && validTimeout(settings.readTimeout());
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
            @NotNull SecretValue jwtSigningKey, @NotNull SecretValue serviceSigningKey) {}

    public record QueryProxySettings(
            @NotBlank String endpoint,
            @NotNull Duration connectTimeout,
            @NotNull Duration readTimeout) {}
}
