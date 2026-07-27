package com.huaweidb.queryproxy.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class QueryDataSourceConfiguration {

    @Bean(destroyMethod = "close")
    HikariDataSource queryDataSource(QueryProxyProperties properties) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("huaweidb-query-readonly");
        config.setJdbcUrl(properties.datasourceUrl());
        config.setUsername(properties.datasourceUsername());
        config.setPassword(properties.datasourcePassword().reveal());
        config.setReadOnly(true);
        config.setAutoCommit(true);
        config.setMaximumPoolSize(properties.maximumPoolSize());
        config.setMinimumIdle(0);
        config.setConnectionTimeout(properties.connectionTimeout().toMillis());
        config.setValidationTimeout(Math.min(properties.connectionTimeout().toMillis(), 5_000));
        config.setInitializationFailTimeout(-1);
        config.addDataSourceProperty("allowMultiQueries", false);
        config.addDataSourceProperty("readOnlyPropagatesToServer", true);
        config.addDataSourceProperty("useServerPrepStmts", true);
        config.addDataSourceProperty("cachePrepStmts", true);
        config.addDataSourceProperty("socketTimeout", properties.queryTimeout().toMillis());
        return new HikariDataSource(config);
    }
}
