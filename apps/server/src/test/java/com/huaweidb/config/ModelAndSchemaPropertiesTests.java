package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ModelAndSchemaPropertiesTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(PropertiesConfiguration.class)
                    .withPropertyValues(
                            "huaweidb.model-gateway.prompt-version=query-ir-v1",
                            "huaweidb.model-gateway.structured-output-mode=JSON_SCHEMA",
                            "huaweidb.model-gateway.maximum-concurrent-requests=8",
                            "huaweidb.model-gateway.concurrency-acquire-timeout=2s",
                            "huaweidb.model-gateway.maximum-output-tokens=4096",
                            "huaweidb.model-gateway.maximum-retries=1",
                            "huaweidb.model-gateway.temperature=0",
                            "huaweidb.schema-retrieval.data-source-id=test-mysql",
                            "huaweidb.schema-retrieval.maximum-chunks=12",
                            "huaweidb.schema-retrieval.candidate-limit=64",
                            "huaweidb.schema-retrieval.maximum-chunk-characters=1200",
                            "huaweidb.schema-retrieval.embedding-dimensions=128",
                            "huaweidb.schema-retrieval.embedding-version=local-hash-v1",
                            "huaweidb.schema-retrieval.synchronization-interval=15m",
                            "huaweidb.schema-retrieval.include-comments=false");

    @Test
    void bindsBoundedModelAndRetrievalConfiguration() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ModelGatewayProperties.class).maximumRetries())
                            .isOne();
                    assertThat(context.getBean(ModelGatewayProperties.class).structuredOutputMode())
                            .isEqualTo(ModelGatewayProperties.StructuredOutputMode.JSON_SCHEMA);
                    assertThat(context.getBean(SchemaRetrievalProperties.class).includeComments())
                            .isFalse();
                });
    }

    @Test
    void rejectsCandidateLimitBelowPromptChunkLimit() {
        contextRunner
                .withPropertyValues(
                        "huaweidb.schema-retrieval.maximum-chunks=16",
                        "huaweidb.schema-retrieval.candidate-limit=8")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsUnboundedModelConcurrencyTimeout() {
        contextRunner
                .withPropertyValues("huaweidb.model-gateway.concurrency-acquire-timeout=31s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsUnknownStructuredOutputMode() {
        contextRunner
                .withPropertyValues(
                        "huaweidb.model-gateway.structured-output-mode=UNCONTROLLED_TEXT")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({ModelGatewayProperties.class, SchemaRetrievalProperties.class})
    static class PropertiesConfiguration {}
}
