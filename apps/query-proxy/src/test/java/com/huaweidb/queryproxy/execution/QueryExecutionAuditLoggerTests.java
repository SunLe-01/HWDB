package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class QueryExecutionAuditLoggerTests {

    @Test
    void extractsOnlyBoundedJdbcDiagnostics() {
        SQLException cause = new SQLException("sensitive database message", "42000", 1064);
        QueryProxyException exception = new QueryProxyException(ErrorCode.DATASOURCE_ERROR, cause);

        QueryExecutionAuditLogger.FailureDiagnostics diagnostics =
                QueryExecutionAuditLogger.diagnostics(exception);

        assertThat(diagnostics.causeType()).isEqualTo("SQLException");
        assertThat(diagnostics.sqlState()).isEqualTo("42000");
        assertThat(diagnostics.vendorCode()).isEqualTo(1064);
        assertThat(diagnostics.toString()).doesNotContain("sensitive database message");
    }
}
