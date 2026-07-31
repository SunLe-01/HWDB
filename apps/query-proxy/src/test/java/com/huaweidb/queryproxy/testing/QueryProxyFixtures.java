package com.huaweidb.queryproxy.testing;

import com.huaweidb.config.security.SecretValue;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.validate.SqlConformanceEnum;

public final class QueryProxyFixtures {

    public static final Instant NOW = Instant.parse("2026-07-28T06:00:00Z");
    public static final String SIGNING_KEY = "test-only-Service-7mQ2xR9vK4nT8pW5";

    private QueryProxyFixtures() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static QueryProxyProperties properties() {
        return properties(60, 2);
    }

    public static QueryProxyProperties properties(
            int queriesPerMinute, int maximumConcurrentPerSubject) {
        return properties(queriesPerMinute, maximumConcurrentPerSubject, 10_000_000L);
    }

    public static QueryProxyProperties properties(
            int queriesPerMinute, int maximumConcurrentPerSubject, long maximumCostPerMinute) {
        return new QueryProxyProperties(
                QueryProxyProperties.RuntimeEnvironment.TEST,
                "jdbc:mysql://127.0.0.1:3306/analytics",
                "query_readonly",
                new SecretValue("test-only-QueryDb-7vN2mQ9x"),
                "test-mysql",
                "mysql-primary",
                new SecretValue(SIGNING_KEY),
                "huaweidb-server",
                List.of("local-v3"),
                List.of("analytics.orders", "analytics.regions"),
                List.of("AVG", "COUNT", "RIGHT", "SUM"),
                Duration.ofSeconds(5),
                Duration.ofSeconds(30),
                Duration.ofSeconds(60),
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                4,
                10_000,
                1_000_000L,
                queriesPerMinute,
                maximumConcurrentPerSubject,
                1_000,
                Duration.ofSeconds(2),
                maximumCostPerMinute,
                List.of());
    }

    public static ExecuteApprovedQuery approvedRequest() {
        return approvedRequest("request-1", 10);
    }

    public static QueryProxyProperties propertiesWithEngines(
            List<QueryProxyProperties.EngineSettings> engines) {
        QueryProxyProperties source = properties();
        return new QueryProxyProperties(
                source.environment(),
                source.datasourceUrl(),
                source.datasourceUsername(),
                source.datasourcePassword(),
                source.dataSourceId(),
                source.defaultEngineId(),
                source.serviceSigningKey(),
                source.trustedServiceIdentity(),
                source.acceptedPolicyVersions(),
                source.allowedTables(),
                source.allowedFunctions(),
                source.connectionTimeout(),
                source.queryTimeout(),
                source.signatureTolerance(),
                source.maximumRequestLifetime(),
                source.cacheTtl(),
                source.maximumPoolSize(),
                source.maximumRows(),
                source.maximumCost(),
                source.queriesPerMinute(),
                source.maximumConcurrentPerSubject(),
                source.cacheMaximumSize(),
                source.queueAcquireTimeout(),
                source.maximumCostPerMinute(),
                engines);
    }

    public static ExecuteApprovedQuery route(
            ExecuteApprovedQuery source, String engineId, long estimatedCost) {
        return new ExecuteApprovedQuery(
                source.contractVersion(),
                source.requestId(),
                source.traceId(),
                source.queryId(),
                source.serviceIdentity(),
                source.subjectId(),
                source.authorizationScopeHash(),
                source.domainId(),
                engineId,
                source.semanticModelVersion(),
                source.policyVersion(),
                source.irHash(),
                source.astHash(),
                source.sql(),
                source.parameters(),
                source.referencedTables(),
                source.referencedColumns(),
                source.allowedFunctions(),
                source.maskedOutputIds(),
                source.timeoutMs(),
                source.maxRows(),
                source.maxCost(),
                estimatedCost,
                source.issuedAt(),
                source.expiresAt());
    }

    public static ExecuteApprovedQuery approvedRequest(String requestId, long maxRows) {
        String sql =
                canonical(
                        """
                        SELECT /*+ HDB_REQUEST_ID('%s') */
                               RIGHT(t1.region_code, 4) AS `dimension:region`,
                               SUM(t0.amount) AS `metric:sales`
                        FROM analytics.orders AS t0
                        INNER JOIN analytics.regions AS t1
                          ON t0.region_id = t1.region_id
                        WHERE t1.region_code = ?
                          AND t0.ordered_at >= ?
                          AND t0.ordered_at < ?
                        GROUP BY t1.region_code
                        ORDER BY `metric:sales` DESC
                        LIMIT %d
                        """
                                .formatted(requestId, maxRows));
        return new ExecuteApprovedQuery(
                ContractVersions.V1,
                requestId,
                "0123456789abcdef0123456789abcdef",
                "query-1",
                "huaweidb-server",
                "subject-1",
                "retail",
                "retail-v1",
                "local-v3",
                "a".repeat(64),
                astHash(sql),
                sql,
                List.of(
                        new ExecuteApprovedQuery.QueryParameter(
                                0, ExecuteApprovedQuery.ParameterType.STRING, "EAST"),
                        new ExecuteApprovedQuery.QueryParameter(
                                1,
                                ExecuteApprovedQuery.ParameterType.TIMESTAMP,
                                "2025-12-31T16:00:00Z"),
                        new ExecuteApprovedQuery.QueryParameter(
                                2,
                                ExecuteApprovedQuery.ParameterType.TIMESTAMP,
                                "2026-01-31T16:00:00Z")),
                List.of("analytics.orders", "analytics.regions"),
                List.of(
                        "analytics.orders.amount",
                        "analytics.orders.ordered_at",
                        "analytics.orders.region_id",
                        "analytics.regions.region_code",
                        "analytics.regions.region_id"),
                List.of("RIGHT", "SUM"),
                List.of("dimension:region"),
                10_000,
                maxRows,
                100_000,
                NOW,
                NOW.plusSeconds(60));
    }

    private static String canonical(String sql) {
        try {
            SqlNode parsed = parser(sql);
            return parsed.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
        } catch (SqlParseException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String astHash(String sql) {
        try {
            SqlNode parsed = parser(sql);
            SqlSelect select;
            if (parsed instanceof SqlOrderBy orderBy
                    && orderBy.query instanceof SqlSelect orderedSelect) {
                orderedSelect.setOrderBy(orderBy.orderList);
                orderedSelect.setOffset(orderBy.offset);
                orderedSelect.setFetch(orderBy.fetch);
                select = orderedSelect;
            } else {
                select = (SqlSelect) parsed;
            }
            SqlSelect copy = (SqlSelect) select.clone(SqlParserPos.ZERO);
            copy.setHints(SqlNodeList.EMPTY);
            String canonical = copy.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (SqlParseException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static SqlNode parser(String sql) throws SqlParseException {
        return SqlParser.create(
                        sql,
                        SqlParser.config()
                                .withLex(Lex.MYSQL)
                                .withConformance(SqlConformanceEnum.MYSQL_5))
                .parseStmt();
    }
}
