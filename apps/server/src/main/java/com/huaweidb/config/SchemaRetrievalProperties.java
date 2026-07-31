package com.huaweidb.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("huaweidb.schema-retrieval")
public record SchemaRetrievalProperties(
        @NotBlank String dataSourceId,
        @Min(1) @Max(32) int maximumChunks,
        @Min(1) @Max(256) int candidateLimit,
        @Min(128) @Max(4096) int maximumChunkCharacters,
        @Min(32) @Max(512) int embeddingDimensions,
        @NotBlank String embeddingVersion,
        @NotNull Duration synchronizationInterval,
        boolean includeComments) {

    @AssertTrue(message = "schema retrieval configuration is outside its bounded range")
    public boolean isBounded() {
        return synchronizationInterval != null
                && synchronizationInterval.compareTo(Duration.ofMinutes(1)) >= 0
                && synchronizationInterval.compareTo(Duration.ofHours(24)) <= 0
                && candidateLimit >= maximumChunks;
    }
}
