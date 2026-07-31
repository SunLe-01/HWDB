package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Types;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApprovedQueryExecutorTests {

    private DataSource dataSource;
    private Connection connection;
    private PreparedStatement statement;
    private ResultSet resultSet;
    private ResultSetMetaData metadata;
    private ApprovedQueryExecutor executor;
    private RunningQueryRegistry runningQueries;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = mock(DataSource.class);
        connection = mock(Connection.class);
        statement = mock(PreparedStatement.class);
        resultSet = mock(ResultSet.class);
        metadata = mock(ResultSetMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.getMetaData()).thenReturn(metadata);
        runningQueries = new RunningQueryRegistry();
        executor =
                new ApprovedQueryExecutor(
                        dataSource, QueryProxyFixtures.properties(), runningQueries);
    }

    @Test
    void bindsTypedParametersAndReturnsControlledResult() throws SQLException {
        when(metadata.getColumnCount()).thenReturn(2);
        when(metadata.getColumnLabel(1)).thenReturn("dimension:region");
        when(metadata.getColumnLabel(2)).thenReturn("metric:sales");
        when(metadata.getColumnType(1)).thenReturn(Types.VARCHAR);
        when(metadata.getColumnType(2)).thenReturn(Types.DECIMAL);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getObject(1)).thenReturn("EAST");
        when(resultSet.getObject(2)).thenReturn(new BigDecimal("120.00"));
        VerifiedQuery query = verified(QueryProxyFixtures.approvedRequest());

        QueryResultCache.CachedExecution execution = executor.execute(query);

        assertThat(execution.result().rows()).hasSize(1);
        assertThat(execution.result().rows().getFirst().cells())
                .extracting(cell -> cell.value())
                .containsExactly("EAST", "120");
        assertThat(execution.result().columns().getFirst().masked()).isTrue();
        assertThat(execution.summary().dataSourceId()).isEqualTo("test-mysql");
        verify(connection).setReadOnly(true);
        verify(statement).setMaxRows(11);
        verify(statement).setString(1, "EAST");
        verify(statement, times(2)).setObject(anyInt(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsResultBeyondApprovedLimit() throws SQLException {
        var request = QueryProxyFixtures.approvedRequest("request-limit", 1);
        when(metadata.getColumnCount()).thenReturn(1);
        when(metadata.getColumnLabel(1)).thenReturn("metric:sales");
        when(metadata.getColumnType(1)).thenReturn(Types.DECIMAL);
        when(resultSet.next()).thenReturn(true, true);
        when(resultSet.getObject(1)).thenReturn(BigDecimal.ONE);

        assertThatThrownBy(() -> executor.execute(verified(request)))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_RESULT_LIMIT_EXCEEDED);
    }

    @Test
    void mapsTimeoutAndDatabaseFailuresToSafeCodes() throws SQLException {
        doThrow(new SQLTimeoutException())
                .doThrow(new SQLException("private topology"))
                .when(statement)
                .executeQuery();
        assertThatThrownBy(() -> executor.execute(verified(QueryProxyFixtures.approvedRequest())))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_TIMEOUT);
        assertThatThrownBy(() -> executor.execute(verified(QueryProxyFixtures.approvedRequest())))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DATASOURCE_ERROR);
    }

    @Test
    void cancelsRunningStatementAndReleasesJdbcResources() throws Exception {
        CountDownLatch executing = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1);
        when(statement.executeQuery())
                .thenAnswer(
                        ignored -> {
                            executing.countDown();
                            if (!cancelled.await(5, TimeUnit.SECONDS)) {
                                throw new SQLTimeoutException("test cancellation was not received");
                            }
                            throw new SQLException("driver cancelled the statement");
                        });
        org.mockito.Mockito.doAnswer(
                        ignored -> {
                            cancelled.countDown();
                            return null;
                        })
                .when(statement)
                .cancel();
        var request = QueryProxyFixtures.approvedRequest("request-cancel", 10);
        CompletableFuture<QueryResultCache.CachedExecution> execution =
                CompletableFuture.supplyAsync(() -> executor.execute(verified(request)));

        assertThat(executing.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(runningQueries.cancel(request.requestId(), request.queryId())).isTrue();
        assertThatThrownBy(execution::join)
                .isInstanceOf(CompletionException.class)
                .cause()
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_CANCELLED);
        assertThat(runningQueries.cancel(request.requestId(), request.queryId())).isFalse();
        verify(statement).cancel();
        verify(statement).close();
        verify(connection).close();
    }

    @Test
    void cancellationDuringResultReadingCannotReturnSuccessfulResult() throws SQLException {
        var request = QueryProxyFixtures.approvedRequest("request-cancel-race", 10);
        when(metadata.getColumnCount()).thenReturn(0);
        when(resultSet.next())
                .thenAnswer(
                        ignored -> {
                            assertThat(
                                            runningQueries.cancel(
                                                    request.requestId(), request.queryId()))
                                    .isTrue();
                            return false;
                        });

        assertThatThrownBy(() -> executor.execute(verified(request)))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_CANCELLED);
        assertThat(runningQueries.cancel(request.requestId(), request.queryId())).isFalse();
        verify(statement).cancel();
    }

    private static VerifiedQuery verified(com.huaweidb.contracts.v1.ExecuteApprovedQuery request) {
        return new VerifiedQuery(request, request.sql(), request.astHash());
    }
}
