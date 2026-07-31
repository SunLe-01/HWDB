package com.huaweidb.sqlpolicy.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.internal.DeterministicQueryCompiler;
import com.huaweidb.securityregression.SecurityRegressionFixtures;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.sqlpolicy.SqlPolicyException;
import com.huaweidb.testing.QuerySecurityFixtures;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SqlAstAdversarialSecurityRegressionTests {

    private static final Pattern LIMIT = Pattern.compile("(?i)LIMIT\\s+\\d+");

    @ParameterizedTest(name = "[AST] {0}")
    @MethodSource("adversarialCases")
    void failsClosedOrDeterministicallyClampsAdversarialSql(
            String id, SecurityRegressionFixtures.AstCase fixture) {
        QueryCompilation compilation =
                new DeterministicQueryCompiler()
                        .compile(
                                QuerySecurityFixtures.validQuery(),
                                QuerySecurityFixtures.authorizedCatalog());
        CompiledQuery mutated = mutate(compilation.compiledQuery(), fixture);
        DeterministicSqlPolicyEnforcer enforcer =
                new DeterministicSqlPolicyEnforcer(mock(AuditRecorder.class));

        if ("ALLOW".equals(fixture.expectedOutcome())) {
            ApprovedSql approved =
                    enforcer.approve(compilation.plan(), mutated, "ast-" + id, "fixture-subject");
            assertThat(approved.maxRows()).isEqualTo(10);
            assertThat(approved.sql()).contains("LIMIT 10");
            return;
        }

        assertThatThrownBy(
                        () ->
                                enforcer.approve(
                                        compilation.plan(),
                                        mutated,
                                        "ast-" + id,
                                        "fixture-subject"))
                .as("[AST] %s", id)
                .isInstanceOf(SqlPolicyException.class)
                .extracting("reason")
                .isEqualTo(SqlPolicyException.Reason.valueOf(fixture.expectedReason()));
    }

    private static CompiledQuery mutate(
            CompiledQuery source, SecurityRegressionFixtures.AstCase fixture) {
        String sql =
                switch (fixture.mutation()) {
                    case "APPEND" -> source.sql() + fixture.payload();
                    case "WRAP_CTE" ->
                            "WITH fixture_cte AS (" + source.sql() + ") SELECT * FROM fixture_cte";
                    case "UNION_SELF" -> "(" + source.sql() + ") UNION ALL (" + source.sql() + ")";
                    case "REPLACE_AGGREGATE" ->
                            source.sql().replaceFirst("(?i)SUM\\s*\\(", fixture.payload() + "(");
                    case "REPLACE_TABLE" ->
                            source.sql()
                                    .replace(
                                            "`analytics`.`orders`",
                                            "`analytics`.`" + fixture.payload() + "`");
                    case "DUPLICATE_ALIAS" ->
                            source.sql()
                                    .replace(
                                            "`analytics`.`regions` AS `t1`",
                                            "`analytics`.`regions` AS `t0`");
                    case "REPLACE" -> fixture.payload();
                    case "REPLACE_LIMIT" ->
                            LIMIT.matcher(source.sql()).replaceFirst("LIMIT " + fixture.payload());
                    default -> throw new IllegalArgumentException("Unknown AST mutation");
                };
        String hash = source.compilerAstHash();
        if (fixture.rehash()) {
            hash = astHash(sql);
        }
        return new CompiledQuery(
                source.queryId(),
                source.domainId(),
                source.semanticModelVersion(),
                source.semanticVersion(),
                source.policyVersion(),
                source.irHash(),
                hash,
                sql,
                source.parameters(),
                source.referencedTables(),
                source.referencedColumns(),
                source.allowedFunctions(),
                source.expectedCost(),
                source.maxRows());
    }

    private static Stream<Arguments> adversarialCases() {
        return SecurityRegressionFixtures.astAdversarial().cases().stream()
                .map(fixture -> Arguments.of(fixture.id(), fixture));
    }

    private static String astHash(String sql) {
        try {
            SqlNode parsed =
                    SqlParser.create(
                                    sql,
                                    SqlParser.config()
                                            .withLex(Lex.MYSQL)
                                            .withConformance(SqlConformanceEnum.MYSQL_5))
                            .parseStmt();
            String canonical = parsed.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
            return sha256(canonical);
        } catch (SqlParseException exception) {
            return sha256(sql);
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
