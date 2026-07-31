package com.huaweidb.queryproxy.config;

import com.huaweidb.queryproxy.execution.QueryEngineRegistry;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class QueryDataSourceConfiguration {

    @Bean(destroyMethod = "close")
    HikariDataSource queryDataSource(QueryProxyProperties properties) {
        QueryProxyProperties.EngineSettings defaultEngine =
                properties.configuredEngines().stream()
                        .filter(engine -> engine.engineId().equals(properties.defaultEngineId()))
                        .findFirst()
                        .orElseThrow(
                                () -> new IllegalStateException("Default query engine is missing"));
        HikariConfig config =
                QueryEngineRegistry.dataSourceConfig(defaultEngine, "huaweidb-query-readonly");
        return new HikariDataSource(config);
    }

    @Bean(destroyMethod = "close")
    QueryEngineRegistry queryEngineRegistry(
            QueryProxyProperties properties, HikariDataSource queryDataSource) {
        return new QueryEngineRegistry(properties, queryDataSource);
    }
}
