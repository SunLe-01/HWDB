package com.huaweidb.queryproxy.config;

import com.huaweidb.config.security.SecretPolicy;
import com.huaweidb.config.security.SecretValue;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.query-proxy")
public record QueryProxyProperties(
        @NotNull RuntimeEnvironment environment,
        @NotBlank String datasourceUrl,
        @NotBlank String datasourceUsername,
        @NotNull SecretValue datasourcePassword,
        @NotNull SecretValue serviceSigningKey,
        @NotNull Duration connectionTimeout,
        @NotNull Duration queryTimeout,
        @Min(1) @Max(10) int maximumPoolSize) {

    @AssertTrue(message = "query proxy configuration security policy rejected one or more values")
    public boolean isSecurityPolicyCompliant() {
        String normalizedUrl = datasourceUrl == null ? "" : datasourceUrl.toLowerCase(Locale.ROOT);
        return environment != null
                && normalizedUrl.startsWith("jdbc:mysql://")
                && !normalizedUrl.contains("allowmultiqueries=true")
                && !normalizedUrl.contains("password=")
                && !normalizedUrl.contains("pwd=")
                && SecretPolicy.isStrong(datasourcePassword, 16)
                && SecretPolicy.isStrong(serviceSigningKey, 32)
                && validTimeout(connectionTimeout, Duration.ofSeconds(1), Duration.ofSeconds(30))
                && validTimeout(queryTimeout, Duration.ofSeconds(1), Duration.ofMinutes(2));
    }

    private static boolean validTimeout(Duration value, Duration minimum, Duration maximum) {
        return value != null && value.compareTo(minimum) >= 0 && value.compareTo(maximum) <= 0;
    }

    public enum RuntimeEnvironment {
        DEV,
        TEST,
        STAGING
    }
}
