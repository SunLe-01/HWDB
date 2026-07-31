package com.huaweidb.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.model-gateway")
public record ModelGatewayProperties(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String promptVersion,
        @NotNull StructuredOutputMode structuredOutputMode,
        @Min(1) @Max(64) int maximumConcurrentRequests,
        @NotNull Duration concurrencyAcquireTimeout,
        @Min(128) @Max(16384) int maximumOutputTokens,
        @Min(0) @Max(2) int maximumRetries,
        @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal temperature) {

    @AssertTrue(message = "model gateway concurrency timeout is outside its bounded range")
    public boolean isBounded() {
        return concurrencyAcquireTimeout != null
                && concurrencyAcquireTimeout.compareTo(Duration.ofMillis(100)) >= 0
                && concurrencyAcquireTimeout.compareTo(Duration.ofSeconds(30)) <= 0;
    }

    public enum StructuredOutputMode {
        JSON_SCHEMA,
        JSON_OBJECT
    }
}
