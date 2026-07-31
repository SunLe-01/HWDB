package com.huaweidb.queryproxy.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.config.security.SecretValue;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApprovedQueryVerifierTests {

    private ApprovedQueryVerifier verifier;

    @BeforeEach
    void setUp() {
        verifier =
                new ApprovedQueryVerifier(
                        QueryProxyFixtures.properties(),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
    }

    @Test
    void verifiesAstHashObjectsFunctionsParametersAndLimit() {
        ExecuteApprovedQuery request = QueryProxyFixtures.approvedRequest();

        VerifiedQuery verified = verifier.verify(request, QueryProxyFixtures.NOW);

        assertThat(verified.queryFingerprint()).isEqualTo(request.astHash());
        assertThat(verified.canonicalSql()).contains("HDB_REQUEST_ID", "LIMIT 10");
    }

    @Test
    void rejectsForgedHashAndAdditionalObject() {
        ExecuteApprovedQuery request = QueryProxyFixtures.approvedRequest();
        ExecuteApprovedQuery forged = copy(request, "b".repeat(64), request.referencedTables());
        ExecuteApprovedQuery extraObject =
                copy(
                        request,
                        request.astHash(),
                        java.util.stream.Stream.concat(
                                        request.referencedTables().stream(),
                                        java.util.stream.Stream.of("analytics.secret_table"))
                                .toList());

        assertRejected(forged);
        assertRejected(extraObject);
    }

    @Test
    void rejectsExpiredOrUnacceptedPolicyVersion() {
        ExecuteApprovedQuery request = QueryProxyFixtures.approvedRequest();
        ExecuteApprovedQuery unaccepted =
                new ExecuteApprovedQuery(
                        request.contractVersion(),
                        request.requestId(),
                        request.traceId(),
                        request.queryId(),
                        request.serviceIdentity(),
                        request.subjectId(),
                        request.domainId(),
                        request.semanticModelVersion(),
                        "old-policy",
                        request.irHash(),
                        request.astHash(),
                        request.sql(),
                        request.parameters(),
                        request.referencedTables(),
                        request.referencedColumns(),
                        request.allowedFunctions(),
                        request.maskedOutputIds(),
                        request.timeoutMs(),
                        request.maxRows(),
                        request.maxCost(),
                        request.issuedAt(),
                        request.expiresAt());

        assertRejected(unaccepted);
        assertThatThrownBy(() -> verifier.verify(request, QueryProxyFixtures.NOW.minusSeconds(1)))
                .isInstanceOf(QueryProxyException.class);
    }

    @Test
    void routesOnlyConfiguredDomainCapableEngineAndEnforcesItsCostBudget() {
        QueryProxyProperties base = QueryProxyFixtures.properties();
        QueryProxyProperties.EngineSettings trino =
                new QueryProxyProperties.EngineSettings(
                        "trino-secondary",
                        QueryProxyProperties.EngineType.TRINO,
                        "test-trino",
                        "jdbc:trino://127.0.0.1:8080/analytics/default",
                        "query_readonly",
                        new SecretValue("test-only-TrinoDb-7vN2mQ9x"),
                        List.of("retail"),
                        base.allowedTables(),
                        base.allowedFunctions(),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(30),
                        4,
                        10_000,
                        90_000,
                        500_000);
        ApprovedQueryVerifier multiEngineVerifier =
                new ApprovedQueryVerifier(
                        QueryProxyFixtures.propertiesWithEngines(
                                List.of(base.configuredEngines().getFirst(), trino)),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        ExecuteApprovedQuery request =
                QueryProxyFixtures.route(
                        QueryProxyFixtures.approvedRequest(), "trino-secondary", 80_000);

        VerifiedQuery verified = multiEngineVerifier.verify(request, QueryProxyFixtures.NOW);

        assertThat(verified.canonicalSql()).contains("HDB_REQUEST_ID", "FETCH NEXT 10 ROWS ONLY");
        assertThatThrownBy(
                        () ->
                                multiEngineVerifier.verify(
                                        QueryProxyFixtures.route(request, "missing-engine", 80_000),
                                        QueryProxyFixtures.NOW))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_ENGINE_UNAVAILABLE);
        assertThatThrownBy(
                        () ->
                                multiEngineVerifier.verify(
                                        QueryProxyFixtures.route(
                                                request, "trino-secondary", 100_000),
                                        QueryProxyFixtures.NOW))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_COST_LIMIT_EXCEEDED);
    }

    private void assertRejected(ExecuteApprovedQuery request) {
        assertThatThrownBy(() -> verifier.verify(request, QueryProxyFixtures.NOW))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SQL_POLICY_REJECTED);
    }

    private static ExecuteApprovedQuery copy(
            ExecuteApprovedQuery source, String astHash, java.util.List<String> tables) {
        return new ExecuteApprovedQuery(
                source.contractVersion(),
                source.requestId(),
                source.traceId(),
                source.queryId(),
                source.serviceIdentity(),
                source.subjectId(),
                source.domainId(),
                source.semanticModelVersion(),
                source.policyVersion(),
                source.irHash(),
                astHash,
                source.sql(),
                source.parameters(),
                tables,
                source.referencedColumns(),
                source.allowedFunctions(),
                source.maskedOutputIds(),
                source.timeoutMs(),
                source.maxRows(),
                source.maxCost(),
                source.issuedAt(),
                source.expiresAt());
    }
}
