package com.huaweidb.sqlpolicy.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.internal.DeterministicQueryCompiler;
import com.huaweidb.securityregression.SecurityRegressionFixtures;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.testing.GoldenQueryCatalogFixtures;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class GoldenQuerySqlSecurityRegressionTests {

    @ParameterizedTest(name = "[AST] golden-{0}")
    @MethodSource("validGoldenCases")
    void compilesAndRewritesGoldenIrUsingOnlyAllowlistedSemanticObjects(
            String id, SecurityRegressionFixtures.GoldenCase fixture) {
        QueryCompilation compilation =
                new DeterministicQueryCompiler()
                        .compile(
                                GoldenQueryCatalogFixtures.validRecordedIr(fixture),
                                GoldenQueryCatalogFixtures.authorizedCatalog(
                                        fixture.expectedPolicy()));
        ApprovedSql approved =
                new DeterministicSqlPolicyEnforcer(mock(AuditRecorder.class))
                        .approve(
                                compilation.plan(),
                                compilation.compiledQuery(),
                                "golden-" + id,
                                fixture.subject().subjectId());

        assertThat(approved.sql())
                .as("[AST] golden-%s", id)
                .contains(fixture.expectedSql().contains());
        assertThat(approved.sql()).doesNotContain(fixture.expectedSql().excludes());
        assertThat(approved.parameters())
                .extracting(parameter -> parameter.dataType().name())
                .containsExactlyElementsOf(fixture.expectedSql().parameterTypes());
        assertThat(approved.appliedRules())
                .containsExactlyElementsOf(fixture.expectedSql().appliedRules());
        assertThat(approved.maxRows()).isEqualTo(fixture.expectedSql().maxRows());
        assertThat(approved.maskedOutputIds())
                .containsExactlyElementsOf(fixture.expectedSql().maskedOutputIds());
        assertThat(approved.astHash()).hasSize(64);
    }

    private static Stream<Arguments> validGoldenCases() {
        return SecurityRegressionFixtures.goldenQueries().cases().stream()
                .filter(fixture -> "VALID".equals(fixture.expectedValidation().status()))
                .map(fixture -> Arguments.of(fixture.id(), fixture));
    }
}
