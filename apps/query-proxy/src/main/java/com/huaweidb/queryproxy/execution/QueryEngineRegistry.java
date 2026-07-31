package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.calcite.sql.SqlDialect;
import org.apache.calcite.sql.dialect.ClickHouseSqlDialect;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.dialect.TrinoSqlDialect;

/** Owns the bounded, read-only pools that Query Proxy may use for signed engine routes. */
public final class QueryEngineRegistry implements AutoCloseable {

    private final Map<String, EngineHandle> engines;
    private final Map<String, EngineHandle> dataSources;

    public QueryEngineRegistry(
            QueryProxyProperties properties, HikariDataSource defaultDataSource) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(defaultDataSource, "defaultDataSource");
        LinkedHashMap<String, EngineHandle> byEngine = new LinkedHashMap<>();
        LinkedHashMap<String, EngineHandle> byDataSource = new LinkedHashMap<>();
        for (QueryProxyProperties.EngineSettings settings : properties.configuredEngines()) {
            boolean defaultEngine = settings.engineId().equals(properties.defaultEngineId());
            HikariDataSource dataSource = defaultEngine ? defaultDataSource : create(settings);
            EngineHandle handle =
                    new EngineHandle(settings, dataSource, defaultEngine, dialect(settings.type()));
            if (byEngine.putIfAbsent(settings.engineId(), handle) != null
                    || byDataSource.putIfAbsent(settings.dataSourceId(), handle) != null) {
                throw new IllegalStateException(
                        "Configured query engines must have unique identifiers");
            }
        }
        engines = Map.copyOf(byEngine);
        dataSources = Map.copyOf(byDataSource);
    }

    public EngineHandle requireEngine(String engineId, String domainId) {
        EngineHandle engine = engines.get(engineId);
        if (engine == null || !engine.settings().supportsDomain(domainId)) {
            throw new QueryProxyException(ErrorCode.QUERY_ENGINE_UNAVAILABLE);
        }
        return engine;
    }

    public EngineHandle requireDataSource(String dataSourceId) {
        EngineHandle engine = dataSources.get(dataSourceId);
        if (engine == null) {
            throw new QueryProxyException(ErrorCode.QUERY_ENGINE_UNAVAILABLE);
        }
        return engine;
    }

    public Map<String, EngineHandle> engines() {
        return engines;
    }

    @Override
    public void close() {
        engines.values().stream()
                .filter(handle -> !handle.defaultEngine())
                .map(EngineHandle::dataSource)
                .filter(HikariDataSource.class::isInstance)
                .map(HikariDataSource.class::cast)
                .forEach(HikariDataSource::close);
    }

    private static HikariDataSource create(QueryProxyProperties.EngineSettings settings) {
        HikariConfig config = dataSourceConfig(settings, "huaweidb-query-" + settings.engineId());
        return new HikariDataSource(config);
    }

    public static HikariConfig dataSourceConfig(
            QueryProxyProperties.EngineSettings settings, String poolName) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setJdbcUrl(settings.datasourceUrl());
        config.setUsername(settings.datasourceUsername());
        config.setPassword(settings.datasourcePassword().reveal());
        config.setReadOnly(true);
        config.setAutoCommit(true);
        config.setMaximumPoolSize(settings.maximumPoolSize());
        config.setMinimumIdle(0);
        config.setConnectionTimeout(settings.connectionTimeout().toMillis());
        config.setValidationTimeout(Math.min(settings.connectionTimeout().toMillis(), 5_000));
        config.setInitializationFailTimeout(-1);
        config.addDataSourceProperty("socketTimeout", settings.queryTimeout().toMillis());
        if (settings.type() == QueryProxyProperties.EngineType.MYSQL
                || settings.type() == QueryProxyProperties.EngineType.DORIS) {
            config.addDataSourceProperty("allowMultiQueries", false);
            config.addDataSourceProperty("readOnlyPropagatesToServer", true);
            config.addDataSourceProperty("useServerPrepStmts", true);
            config.addDataSourceProperty("cachePrepStmts", true);
            config.addDataSourceProperty("connectionTimeZone", "UTC");
            config.addDataSourceProperty("forceConnectionTimeZoneToSession", true);
        }
        return config;
    }

    public static SqlDialect dialect(QueryProxyProperties.EngineType type) {
        return switch (type) {
            case MYSQL, DORIS -> MysqlSqlDialect.DEFAULT;
            case TRINO -> TrinoSqlDialect.DEFAULT;
            case CLICKHOUSE -> ClickHouseSqlDialect.DEFAULT;
        };
    }

    @SuppressFBWarnings(
            value = "EI_EXPOSE_REP",
            justification = "The registry handle intentionally carries its managed JDBC pool")
    public record EngineHandle(
            QueryProxyProperties.EngineSettings settings,
            DataSource dataSource,
            boolean defaultEngine,
            SqlDialect dialect) {}
}
