package com.huaweidb.queryproxy.execution;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ApprovedQueryExecutor {

    private final QueryEngineRegistry engineRegistry;
    private final DataSource testDataSource;
    private final QueryProxyProperties properties;
    private final RunningQueryRegistry runningQueries;

    @Autowired
    ApprovedQueryExecutor(
            QueryEngineRegistry engineRegistry,
            QueryProxyProperties properties,
            RunningQueryRegistry runningQueries) {
        this.engineRegistry = engineRegistry;
        this.testDataSource = null;
        this.properties = properties;
        this.runningQueries = runningQueries;
    }

    ApprovedQueryExecutor(
            DataSource dataSource,
            QueryProxyProperties properties,
            RunningQueryRegistry runningQueries) {
        this.engineRegistry = null;
        this.testDataSource = dataSource;
        this.properties = properties;
        this.runningQueries = runningQueries;
    }

    public QueryResultCache.CachedExecution execute(VerifiedQuery query) {
        long started = System.nanoTime();
        ExecuteApprovedQuery request = query.request();
        QueryEngineRegistry.EngineHandle engine = engine(query);
        try (Connection connection = engine.dataSource().getConnection()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(true);
            try (PreparedStatement statement = connection.prepareStatement(query.canonicalSql())) {
                statement.setQueryTimeout(
                        timeoutSeconds(request.timeoutMs(), engine.settings().queryTimeout()));
                statement.setMaxRows(Math.toIntExact(request.maxRows() + 1));
                bind(statement, request.parameters());
                return executeRegistered(request, engine, statement, started);
            }
        } catch (SQLTimeoutException exception) {
            throw new QueryProxyException(ErrorCode.QUERY_TIMEOUT, exception);
        } catch (SQLException exception) {
            if ("HYT00".equals(exception.getSQLState())
                    || "HYT01".equals(exception.getSQLState())) {
                throw new QueryProxyException(ErrorCode.QUERY_TIMEOUT, exception);
            }
            throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR, exception);
        }
    }

    private QueryResultCache.CachedExecution executeRegistered(
            ExecuteApprovedQuery request,
            QueryEngineRegistry.EngineHandle engine,
            PreparedStatement statement,
            long started)
            throws SQLException {
        try (RunningQueryRegistry.Registration registration =
                runningQueries.register(request.requestId(), request.queryId(), statement)) {
            try (ResultSet resultSet = statement.executeQuery()) {
                QueryResult result = readResult(request, resultSet);
                long durationMillis = elapsedMillis(started);
                ApprovedQueryResult.ExecutionSummary summary =
                        new ApprovedQueryResult.ExecutionSummary(
                                engine.settings().dataSourceId(),
                                result.rows().size(),
                                durationMillis,
                                null,
                                false);
                QueryResultCache.CachedExecution execution =
                        new QueryResultCache.CachedExecution(result, summary);
                if (registration.finish()) {
                    throw new QueryProxyException(ErrorCode.QUERY_CANCELLED);
                }
                return execution;
            } catch (SQLException exception) {
                if (registration.wasCancelled()) {
                    throw new QueryProxyException(ErrorCode.QUERY_CANCELLED, exception);
                }
                throw exception;
            }
        }
    }

    private QueryResult readResult(ExecuteApprovedQuery request, ResultSet resultSet)
            throws SQLException {
        ResultSetMetaData metadata = resultSet.getMetaData();
        List<QueryResult.ResultColumn> columns = new ArrayList<>();
        Set<String> columnIds = new HashSet<>();
        Set<String> masked = Set.copyOf(request.maskedOutputIds());
        for (int index = 1; index <= metadata.getColumnCount(); index++) {
            String columnId = metadata.getColumnLabel(index);
            if (columnId == null
                    || columnId.isBlank()
                    || columnId.length() > 128
                    || !columnIds.add(columnId)) {
                throw new QueryProxyException(ErrorCode.DATASOURCE_ERROR);
            }
            columns.add(
                    new QueryResult.ResultColumn(
                            columnId,
                            columnId,
                            resultType(metadata.getColumnType(index)),
                            masked.contains(columnId)));
        }

        List<QueryResult.ResultRow> rows = new ArrayList<>();
        while (resultSet.next()) {
            if (rows.size() >= request.maxRows()) {
                throw new QueryProxyException(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED);
            }
            List<QueryResult.ResultCell> cells = new ArrayList<>();
            for (int index = 1; index <= columns.size(); index++) {
                cells.add(
                        new QueryResult.ResultCell(
                                columns.get(index - 1).columnId(),
                                resultValue(resultSet.getObject(index))));
            }
            rows.add(new QueryResult.ResultRow(cells));
        }
        Instant generatedAt = Instant.now();
        return new QueryResult(
                ContractVersions.V1,
                request.queryId(),
                generatedAt,
                QueryResult.Presentation.TABLE,
                null,
                columns,
                rows);
    }

    private int timeoutSeconds(long requestedMillis, java.time.Duration engineTimeout) {
        long effective = Math.min(requestedMillis, engineTimeout.toMillis());
        return Math.toIntExact(Math.max(1, (effective + 999) / 1000));
    }

    private QueryEngineRegistry.EngineHandle engine(VerifiedQuery query) {
        if (engineRegistry != null) {
            return engineRegistry.requireEngine(
                    query.request().engineId(), query.request().domainId());
        }
        QueryProxyProperties.EngineSettings settings =
                properties.configuredEngines().stream()
                        .filter(value -> value.engineId().equals(query.request().engineId()))
                        .findFirst()
                        .orElseThrow(
                                () -> new QueryProxyException(ErrorCode.QUERY_ENGINE_UNAVAILABLE));
        return new QueryEngineRegistry.EngineHandle(
                settings, testDataSource, true, QueryEngineRegistry.dialect(settings.type()));
    }

    private static void bind(
            PreparedStatement statement, List<ExecuteApprovedQuery.QueryParameter> parameters)
            throws SQLException {
        for (ExecuteApprovedQuery.QueryParameter parameter : parameters) {
            int jdbcIndex = parameter.index() + 1;
            String value = parameter.value();
            switch (parameter.dataType()) {
                case STRING -> statement.setString(jdbcIndex, value);
                case INTEGER -> statement.setObject(jdbcIndex, new BigInteger(value), Types.BIGINT);
                case DECIMAL -> statement.setBigDecimal(jdbcIndex, new BigDecimal(value));
                case BOOLEAN -> statement.setBoolean(jdbcIndex, Boolean.parseBoolean(value));
                case DATE -> statement.setObject(jdbcIndex, LocalDate.parse(value));
                case TIMESTAMP -> statement.setObject(jdbcIndex, OffsetDateTime.parse(value));
                default -> throw new QueryProxyException(ErrorCode.SQL_POLICY_REJECTED);
            }
        }
    }

    private static QueryResult.DataType resultType(int jdbcType) {
        return switch (jdbcType) {
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT ->
                    QueryResult.DataType.INTEGER;
            case Types.NUMERIC, Types.DECIMAL, Types.FLOAT, Types.REAL, Types.DOUBLE ->
                    QueryResult.DataType.DECIMAL;
            case Types.BOOLEAN, Types.BIT -> QueryResult.DataType.BOOLEAN;
            case Types.DATE -> QueryResult.DataType.DATE;
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> QueryResult.DataType.TIMESTAMP;
            default -> QueryResult.DataType.STRING;
        };
    }

    private static String resultValue(Object value) {
        return switch (value) {
            case null -> null;
            case BigDecimal decimal -> decimal.stripTrailingZeros().toPlainString();
            case Date date -> date.toLocalDate().toString();
            case Timestamp timestamp -> timestamp.toInstant().toString();
            case byte[] bytes -> java.util.HexFormat.of().formatHex(bytes);
            default -> value.toString();
        };
    }

    private static long elapsedMillis(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }
}
