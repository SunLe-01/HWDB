package com.huaweidb.queryproxy.verification;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.testing.ProxySecurityRegressionFixtures;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ApprovedQueryVerifierSecurityRegressionTests {

    @ParameterizedTest(name = "[PROXY] {0}")
    @MethodSource("verifierCases")
    void revalidatesEveryApprovedQueryPropertyAtTheNetworkBoundary(
            String id, ProxySecurityRegressionFixtures.ProxyCase fixture) {
        ApprovedQueryVerifier verifier =
                new ApprovedQueryVerifier(
                        QueryProxyFixtures.properties(),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        ExecuteApprovedQuery mutated = mutate(QueryProxyFixtures.approvedRequest(), fixture);

        assertThatThrownBy(() -> verifier.verify(mutated, QueryProxyFixtures.NOW))
                .as("[PROXY] %s", id)
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.valueOf(fixture.expectedErrorCode()));
    }

    private static ExecuteApprovedQuery mutate(
            ExecuteApprovedQuery source, ProxySecurityRegressionFixtures.ProxyCase fixture) {
        return switch (fixture.mutation()) {
            case "FORGED_AST_HASH" ->
                    copy(
                            source,
                            "b".repeat(64),
                            source.sql(),
                            source.policyVersion(),
                            source.referencedTables(),
                            source.parameters(),
                            source.maxRows());
            case "ADDITIONAL_TABLE" ->
                    copy(
                            source,
                            source.astHash(),
                            source.sql(),
                            source.policyVersion(),
                            Stream.concat(
                                            source.referencedTables().stream(),
                                            Stream.of("analytics.secret_table"))
                                    .toList(),
                            source.parameters(),
                            source.maxRows());
            case "MISSING_HINT" ->
                    copy(
                            source,
                            source.astHash(),
                            source.sql().replaceFirst("/\\*\\+[^*]*\\*/\\s*", ""),
                            source.policyVersion(),
                            source.referencedTables(),
                            source.parameters(),
                            source.maxRows());
            case "UNACCEPTED_POLICY" ->
                    copy(
                            source,
                            source.astHash(),
                            source.sql(),
                            "retired-policy",
                            source.referencedTables(),
                            source.parameters(),
                            source.maxRows());
            case "EXCESSIVE_LIMIT" ->
                    copy(
                            source,
                            source.astHash(),
                            source.sql().replace("LIMIT 10", "LIMIT 11"),
                            source.policyVersion(),
                            source.referencedTables(),
                            source.parameters(),
                            source.maxRows());
            case "PARAMETER_GAP" ->
                    copy(
                            source,
                            source.astHash(),
                            source.sql(),
                            source.policyVersion(),
                            source.referencedTables(),
                            List.of(
                                    source.parameters().get(0),
                                    new ExecuteApprovedQuery.QueryParameter(
                                            2,
                                            source.parameters().get(1).dataType(),
                                            source.parameters().get(1).value()),
                                    source.parameters().get(2)),
                            source.maxRows());
            default -> throw new IllegalArgumentException("Unknown verifier mutation");
        };
    }

    private static ExecuteApprovedQuery copy(
            ExecuteApprovedQuery source,
            String astHash,
            String sql,
            String policyVersion,
            List<String> tables,
            List<ExecuteApprovedQuery.QueryParameter> parameters,
            long maxRows) {
        return new ExecuteApprovedQuery(
                source.contractVersion(),
                source.requestId(),
                source.traceId(),
                source.queryId(),
                source.serviceIdentity(),
                source.subjectId(),
                source.domainId(),
                source.semanticModelVersion(),
                policyVersion,
                source.irHash(),
                astHash,
                sql,
                parameters,
                tables,
                source.referencedColumns(),
                source.allowedFunctions(),
                source.maskedOutputIds(),
                source.timeoutMs(),
                maxRows,
                source.maxCost(),
                source.issuedAt(),
                source.expiresAt());
    }

    private static Stream<Arguments> verifierCases() {
        return ProxySecurityRegressionFixtures.cases("VERIFIER").stream()
                .map(fixture -> Arguments.of(fixture.id(), fixture));
    }
}
