package com.huaweidb.queryproxy.config;

import com.huaweidb.config.security.SecretPolicy;
import com.huaweidb.config.security.SecretValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.query-proxy")
public record QueryProxyProperties(
        @NotNull RuntimeEnvironment environment,
        @NotBlank String datasourceUrl,
        @NotBlank String datasourceUsername,
        @NotNull SecretValue datasourcePassword,
        @NotBlank String dataSourceId,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$") String defaultEngineId,
        @NotNull SecretValue serviceSigningKey,
        @NotBlank String trustedServiceIdentity,
        @NotEmpty @Size(max = 16) List<@NotBlank String> acceptedPolicyVersions,
        @NotEmpty @Size(max = 256) List<@NotBlank String> allowedTables,
        @NotEmpty @Size(max = 64) List<@NotBlank String> allowedFunctions,
        @NotNull Duration connectionTimeout,
        @NotNull Duration queryTimeout,
        @NotNull Duration signatureTolerance,
        @NotNull Duration maximumRequestLifetime,
        @NotNull Duration cacheTtl,
        @Min(1) @Max(10) int maximumPoolSize,
        @Min(1) @Max(10000) int maximumRows,
        @Min(1) long maximumCost,
        @Min(1) @Max(10000) int queriesPerMinute,
        @Min(1) @Max(100) int maximumConcurrentPerSubject,
        @Min(1) @Max(100000) long cacheMaximumSize,
        @NotNull Duration queueAcquireTimeout,
        @Min(1) long maximumCostPerMinute,
        @NotNull @Valid @Size(max = 16) List<EngineSettings> engines) {

    public QueryProxyProperties {
        acceptedPolicyVersions =
                acceptedPolicyVersions == null ? List.of() : List.copyOf(acceptedPolicyVersions);
        allowedTables = allowedTables == null ? List.of() : List.copyOf(allowedTables);
        allowedFunctions = allowedFunctions == null ? List.of() : List.copyOf(allowedFunctions);
        engines = engines == null ? List.of() : List.copyOf(engines);
    }

    @AssertTrue(message = "query proxy configuration security policy rejected one or more values")
    public boolean isSecurityPolicyCompliant() {
        return environment != null
                && validEngine(primaryEngine())
                && configuredEnginesAreValid()
                && SecretPolicy.isStrong(serviceSigningKey, 32)
                && validTimeout(connectionTimeout, Duration.ofSeconds(1), Duration.ofSeconds(30))
                && validTimeout(queryTimeout, Duration.ofSeconds(1), Duration.ofMinutes(2))
                && validTimeout(signatureTolerance, Duration.ofSeconds(1), Duration.ofMinutes(5))
                && validTimeout(
                        maximumRequestLifetime, Duration.ofSeconds(1), Duration.ofMinutes(5))
                && validTimeout(cacheTtl, Duration.ofSeconds(1), Duration.ofMinutes(10))
                && validTimeout(queueAcquireTimeout, Duration.ofMillis(1), Duration.ofSeconds(30));
    }

    public List<EngineSettings> configuredEngines() {
        return engines.isEmpty() ? List.of(primaryEngine()) : engines;
    }

    private boolean configuredEnginesAreValid() {
        Set<String> engineIds = new HashSet<>();
        Set<String> dataSourceIds = new HashSet<>();
        for (EngineSettings engine : configuredEngines()) {
            if (!validEngine(engine)
                    || !engineIds.add(engine.engineId())
                    || !dataSourceIds.add(engine.dataSourceId())) {
                return false;
            }
        }
        return engineIds.contains(defaultEngineId);
    }

    private EngineSettings primaryEngine() {
        return new EngineSettings(
                defaultEngineId,
                EngineType.MYSQL,
                dataSourceId,
                datasourceUrl,
                datasourceUsername,
                datasourcePassword,
                List.of("*"),
                allowedTables,
                allowedFunctions,
                connectionTimeout,
                queryTimeout,
                maximumPoolSize,
                maximumRows,
                maximumCost,
                maximumCostPerMinute);
    }

    private static boolean validEngine(EngineSettings engine) {
        if (engine == null || engine.type() == null || engine.datasourceUrl() == null) {
            return false;
        }
        String normalizedUrl = engine.datasourceUrl().toLowerCase(Locale.ROOT);
        boolean validProtocol =
                switch (engine.type()) {
                    case MYSQL, DORIS -> normalizedUrl.startsWith("jdbc:mysql://");
                    case TRINO -> normalizedUrl.startsWith("jdbc:trino://");
                    case CLICKHOUSE -> normalizedUrl.startsWith("jdbc:clickhouse://");
                };
        return validProtocol
                && !normalizedUrl.contains("allowmultiqueries=true")
                && !normalizedUrl.contains("password=")
                && !normalizedUrl.contains("pwd=")
                && SecretPolicy.isStrong(engine.datasourcePassword(), 16)
                && validTimeout(
                        engine.connectionTimeout(), Duration.ofSeconds(1), Duration.ofSeconds(30))
                && validTimeout(
                        engine.queryTimeout(), Duration.ofSeconds(1), Duration.ofMinutes(2));
    }

    private static boolean validTimeout(Duration value, Duration minimum, Duration maximum) {
        return value != null && value.compareTo(minimum) >= 0 && value.compareTo(maximum) <= 0;
    }

    public enum RuntimeEnvironment {
        DEV,
        TEST,
        STAGING
    }

    public enum EngineType {
        MYSQL,
        DORIS,
        TRINO,
        CLICKHOUSE
    }

    public record EngineSettings(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$") String engineId,
            @NotNull EngineType type,
            @NotBlank @Size(max = 128) String dataSourceId,
            @NotBlank String datasourceUrl,
            @NotBlank String datasourceUsername,
            @NotNull SecretValue datasourcePassword,
            @NotEmpty @Size(max = 64) List<@NotBlank @Size(max = 128) String> supportedDomains,
            @NotEmpty @Size(max = 256) List<@NotBlank @Size(max = 256) String> allowedTables,
            @NotEmpty @Size(max = 64) List<@NotBlank @Size(max = 64) String> allowedFunctions,
            @NotNull Duration connectionTimeout,
            @NotNull Duration queryTimeout,
            @Min(1) @Max(10) int maximumPoolSize,
            @Min(1) @Max(10000) int maximumRows,
            @Min(1) long maximumCost,
            @Min(1) long maximumCostPerMinute) {

        public EngineSettings {
            supportedDomains = List.copyOf(supportedDomains);
            allowedTables = List.copyOf(allowedTables);
            allowedFunctions = List.copyOf(allowedFunctions);
        }

        public boolean supportsDomain(String domainId) {
            return supportedDomains.contains("*") || supportedDomains.contains(domainId);
        }
    }
}
