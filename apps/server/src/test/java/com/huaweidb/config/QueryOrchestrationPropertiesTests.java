package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class QueryOrchestrationPropertiesTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(PropertiesConfiguration.class)
                    .withPropertyValues(
                            "huaweidb.query-orchestration.maximum-concurrent-queries=8",
                            "huaweidb.query-orchestration.queue-capacity=64",
                            "huaweidb.query-orchestration.session-capacity=500",
                            "huaweidb.query-orchestration.event-history-capacity=64",
                            "huaweidb.query-orchestration.maximum-clarification-attempts=3",
                            "huaweidb.query-orchestration.emitter-timeout=2m");

    @Test
    void bindsBoundedOrchestrationConfiguration() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    QueryOrchestrationProperties properties =
                            context.getBean(QueryOrchestrationProperties.class);
                    assertThat(properties.maximumConcurrentQueries()).isEqualTo(8);
                    assertThat(properties.emitterTimeout()).hasMinutes(2);
                });
    }

    @Test
    void rejectsUnboundedEmitterTimeout() {
        contextRunner
                .withPropertyValues("huaweidb.query-orchestration.emitter-timeout=31m")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsUnboundedConcurrency() {
        contextRunner
                .withPropertyValues("huaweidb.query-orchestration.maximum-concurrent-queries=65")
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(QueryOrchestrationProperties.class)
    static class PropertiesConfiguration {}
}
