package com.huaweidb.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.query-orchestration")
public record QueryOrchestrationProperties(
        @Min(1) @Max(64) int maximumConcurrentQueries,
        @Min(1) @Max(1000) int queueCapacity,
        @Min(10) @Max(10000) int sessionCapacity,
        @Min(8) @Max(256) int eventHistoryCapacity,
        @Min(1) @Max(8) int maximumClarificationAttempts,
        @NotNull Duration emitterTimeout) {

    @AssertTrue(message = "query orchestration timeout is outside its bounded range")
    public boolean isBounded() {
        return emitterTimeout != null
                && emitterTimeout.compareTo(Duration.ofSeconds(10)) >= 0
                && emitterTimeout.compareTo(Duration.ofMinutes(30)) <= 0;
    }
}
