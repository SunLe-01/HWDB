package com.huaweidb.sqlpolicy.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.internal.DeterministicQueryCompiler;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.sqlpolicy.SqlPolicyException;
import com.huaweidb.testing.QuerySecurityFixtures;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeterministicSqlPolicyEnforcerTests {

    private AuditRecorder auditRecorder;
    private DeterministicSqlPolicyEnforcer enforcer;
    private QueryCompilation compilation;

    @BeforeEach
    void setUp() {
        auditRecorder = mock(AuditRecorder.class);
        enforcer = new DeterministicSqlPolicyEnforcer(auditRecorder);
        compilation =
                new DeterministicQueryCompiler()
                        .compile(
                                QuerySecurityFixtures.validQuery(),
                                QuerySecurityFixtures.authorizedCatalog());
    }

    @Test
    void injectsRowTimeMaskLimitAndRequestHintThenRevalidates() {
        ApprovedSql approved =
                enforcer.approve(
                        compilation.plan(), compilation.compiledQuery(), "request-1", "subject-1");

        assertThat(approved.sql())
                .contains("HDB_REQUEST_ID")
                .contains("RIGHT")
                .contains("`region_code` = ?")
                .contains("`ordered_at` >= ?")
                .contains("LIMIT 10");
        assertThat(approved.parameters())
                .extracting(parameter -> parameter.value())
                .containsExactly("EAST", "2025-12-31T16:00:00Z", "2026-01-31T16:00:00Z");
        assertThat(approved.maskedOutputIds()).containsExactly("dimension:region");
        assertThat(approved.appliedRules())
                .containsExactly(
                        "COLUMN_MASK", "MAX_ROWS", "REQUEST_TAG", "ROW_FILTER", "TIME_RANGE");
        assertThat(approved.astHash()).hasSize(64);
        verify(auditRecorder).record(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsMultipleStatementsWithoutFallback() {
        CompiledQuery base = compilation.compiledQuery();
        CompiledQuery tampered =
                withSql(base, base.sql() + "; DELETE FROM audit_log", base.compilerAstHash());

        assertThatThrownBy(
                        () ->
                                enforcer.approve(
                                        compilation.plan(), tampered, "request-1", "subject-1"))
                .isInstanceOf(SqlPolicyException.class)
                .extracting("reason")
                .isEqualTo(SqlPolicyException.Reason.PARSE_FAILED);
    }

    @Test
    void rejectsDangerousFunctionEvenWithMatchingHash() throws SqlParseException {
        String sql =
                "SELECT SLEEP(?) AS `metric:sales` "
                        + "FROM `analytics`.`orders` AS `t0` FETCH NEXT 10 ROWS ONLY";
        String canonical = canonical(sql);
        CompiledQuery tampered = withSql(compilation.compiledQuery(), canonical, sha256(canonical));

        assertThatThrownBy(
                        () ->
                                enforcer.approve(
                                        compilation.plan(), tampered, "request-1", "subject-1"))
                .isInstanceOf(SqlPolicyException.class)
                .extracting("reason")
                .isEqualTo(SqlPolicyException.Reason.FUNCTION_NOT_ALLOWED);
    }

    @Test
    void rejectsExtraObjectEvenWhenSqlHashIsRecomputed() throws SqlParseException {
        String sql =
                "SELECT SUM(`t0`.`amount`) AS `metric:sales` "
                        + "FROM `analytics`.`shadow_orders` AS `t0` FETCH NEXT 10 ROWS ONLY";
        String canonical = canonical(sql);
        CompiledQuery tampered = withSql(compilation.compiledQuery(), canonical, sha256(canonical));

        assertThatThrownBy(
                        () ->
                                enforcer.approve(
                                        compilation.plan(), tampered, "request-1", "subject-1"))
                .isInstanceOf(SqlPolicyException.class)
                .extracting("reason")
                .isEqualTo(SqlPolicyException.Reason.OBJECT_MISMATCH);
    }

    private static CompiledQuery withSql(CompiledQuery source, String sql, String hash) {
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

    private static String canonical(String sql) throws SqlParseException {
        SqlNode parsed =
                SqlParser.create(
                                sql,
                                SqlParser.config()
                                        .withLex(Lex.MYSQL)
                                        .withConformance(SqlConformanceEnum.MYSQL_5))
                        .parseStmt();
        return parsed.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
