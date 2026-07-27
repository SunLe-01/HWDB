package com.huaweidb.queryproxy.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class QueryProxyPropertiesTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(PropertiesConfiguration.class)
                    .withPropertyValues(
                            "huaweidb.query-proxy.environment=test",
                            "huaweidb.query-proxy.datasource-url="
                                    + "jdbc:mysql://127.0.0.1:3306/dbgpt_retail_analytics",
                            "huaweidb.query-proxy.datasource-username=test_readonly",
                            "huaweidb.query-proxy.datasource-password=test-only-QueryDb-7vN2mQ9x",
                            "huaweidb.query-proxy.service-signing-key="
                                    + "test-only-Service-7mQ2xR9vK4nT8pW5",
                            "huaweidb.query-proxy.connection-timeout=5s",
                            "huaweidb.query-proxy.query-timeout=30s",
                            "huaweidb.query-proxy.maximum-pool-size=4");

    @Test
    void acceptsConstrainedReadOnlyConfiguration() {
        contextRunner.run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void rejectsEmbeddedPasswordAndMultiStatementConfiguration() {
        contextRunner
                .withPropertyValues(
                        "huaweidb.query-proxy.datasource-url="
                                + "jdbc:mysql://db/analytics?password=hidden"
                                + "&allowMultiQueries=true")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure().toString())
                                    .doesNotContain("hidden");
                        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(QueryProxyProperties.class)
    static class PropertiesConfiguration {}
}
