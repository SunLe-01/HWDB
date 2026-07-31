package com.huaweidb.querycompiler.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.QueryCompilationException;
import com.huaweidb.testing.QuerySecurityFixtures;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeterministicQueryCompilerTests {

    private final DeterministicQueryCompiler compiler = new DeterministicQueryCompiler();

    @Test
    void compilesGoldenIrToStableParameterizedMysqlSql() {
        String attackValue = "EAST' OR 1=1 --";
        QueryValidationResult validation =
                QuerySecurityFixtures.validQuery(
                        null,
                        List.of(
                                new QueryIr.QueryFilter(
                                        "dimension:region",
                                        QueryIr.FilterOperator.EQ,
                                        List.of(attackValue))));

        QueryCompilation first =
                compiler.compile(validation, QuerySecurityFixtures.authorizedCatalog());
        QueryCompilation second =
                compiler.compile(validation, QuerySecurityFixtures.authorizedCatalog());

        assertThat(first).isEqualTo(second);
        assertThat(first.compiledQuery().sql())
                .contains("`analytics`.`orders`")
                .contains("`analytics`.`regions`")
                .contains("?")
                .doesNotContain(attackValue);
        assertThat(first.compiledQuery().parameters())
                .extracting(parameter -> parameter.value())
                .containsExactly(attackValue);
        assertThat(first.compiledQuery().compilerAstHash()).hasSize(64);
        assertThat(first.plan().joins()).hasSize(1);
    }

    @Test
    void compilesComparisonAsConditionalAggregateWithTypedPeriods() {
        QueryValidationResult validation =
                QuerySecurityFixtures.validQuery(
                        new QueryIr.Comparison(QueryIr.ComparisonType.YEAR_OVER_YEAR, 1),
                        List.of());

        QueryCompilation compilation =
                compiler.compile(validation, QuerySecurityFixtures.authorizedCatalog());

        assertThat(compilation.compiledQuery().sql())
                .contains("CASE WHEN")
                .contains("`metric:sales:comparison`");
        assertThat(compilation.compiledQuery().parameters()).hasSize(4);
        assertThat(compilation.plan().comparisonWindow().startInclusive().getYear())
                .isEqualTo(2025);
    }

    @Test
    void compilesDayGrainAsStandardCastInsteadOfQuotedStoredFunction() {
        QueryValidationResult source = QuerySecurityFixtures.validQuery();
        QueryIr ir = source.normalizedIr();
        QueryIr.TimeRange dayRange =
                new QueryIr.TimeRange(
                        ir.timeRange().fieldId(),
                        ir.timeRange().start(),
                        ir.timeRange().end(),
                        ir.timeRange().timeZone(),
                        QueryIr.TimeGranularity.DAY);
        QueryIr dayIr =
                new QueryIr(
                        ir.contractVersion(),
                        ir.irVersion(),
                        ir.queryId(),
                        ir.semanticModelVersion(),
                        ir.metricIds(),
                        List.of("dimension:order_date"),
                        ir.filters(),
                        ir.limit(),
                        ir.domainIds(),
                        dayRange,
                        ir.comparison(),
                        List.of(
                                new QueryIr.QuerySort(
                                        "dimension:order_date", QueryIr.SortDirection.ASC)),
                        ir.topN(),
                        ir.confidence(),
                        ir.clarificationState(),
                        ir.ambiguities());
        QueryValidationResult dayValidation =
                new QueryValidationResult(
                        source.contractVersion(),
                        source.status(),
                        dayIr,
                        source.irHash(),
                        source.clarification(),
                        source.reasonCodes(),
                        source.semanticModelVersion(),
                        source.policyVersion());

        QueryCompilation compilation =
                compiler.compile(dayValidation, QuerySecurityFixtures.authorizedCatalog());

        assertThat(compilation.compiledQuery().sql())
                .contains("CAST(", " AS DATE)")
                .doesNotContain("`DATE`(");
        assertThat(compilation.compiledQuery().allowedFunctions()).contains("CAST");
    }

    @Test
    void rejectsAnythingExceptMatchingValidatedIr() {
        QueryValidationResult valid = QuerySecurityFixtures.validQuery();
        QueryValidationResult rejected =
                new QueryValidationResult(
                        valid.contractVersion(),
                        QueryValidationResult.Status.REJECTED,
                        null,
                        null,
                        null,
                        List.of("ASSET_UNAVAILABLE"),
                        valid.semanticModelVersion(),
                        valid.policyVersion());

        assertThatThrownBy(
                        () -> compiler.compile(rejected, QuerySecurityFixtures.authorizedCatalog()))
                .isInstanceOf(QueryCompilationException.class)
                .extracting("reason")
                .isEqualTo(QueryCompilationException.Reason.VALIDATED_IR_REQUIRED);
    }
}
