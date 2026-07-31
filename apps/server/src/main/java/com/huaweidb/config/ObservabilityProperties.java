package com.huaweidb.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.observability")
public record ObservabilityProperties(
        @NotNull Duration auditRetention,
        @NotNull Duration auditCleanupInterval,
        @Min(100) @Max(120000) long queryP95TargetMs,
        @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal maximumErrorRate,
        @Min(1) @Max(1000) int concurrencyTarget) {

    @AssertTrue(message = "observability durations are outside their bounded ranges")
    public boolean isBounded() {
        return auditRetention != null
                && auditRetention.compareTo(Duration.ofDays(1)) >= 0
                && auditRetention.compareTo(Duration.ofDays(3650)) <= 0
                && auditCleanupInterval != null
                && auditCleanupInterval.compareTo(Duration.ofMinutes(1)) >= 0
                && auditCleanupInterval.compareTo(Duration.ofDays(7)) <= 0;
    }
}
