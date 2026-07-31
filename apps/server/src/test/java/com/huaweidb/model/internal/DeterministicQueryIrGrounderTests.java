package com.huaweidb.model.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.schema.AuthorizedSchemaContext;
import com.huaweidb.schema.RetrievedSchemaChunk;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DeterministicQueryIrGrounderTests {

    @Test
    void resolvesMetricAmbiguityFromOneExactAuthorizedSemanticMatch() {
        QueryIr candidate = candidate(List.of("metric:order_count"));
        AuthorizedSchemaContext schema =
                schema(
                        chunk(
                                "metric:sales_amount",
                                List.of("SEMANTIC_DEPENDENCY", "SEMANTIC_TERM")),
                        chunk("metric:order_count", List.of("VECTOR_SIMILARITY")));

        QueryIr grounded = DeterministicQueryIrGrounder.ground(candidate, schema);

        assertThat(grounded.metricIds()).containsExactly("metric:sales_amount");
        assertThat(grounded.clarificationState()).isEqualTo(QueryIr.ClarificationState.READY);
        assertThat(grounded.ambiguities()).isEmpty();
        assertThat(grounded.timeRange()).isEqualTo(candidate.timeRange());
    }

    @Test
    void keepsAmbiguityWhenMoreThanOneMetricHasAnExactMatch() {
        QueryIr candidate = candidate(List.of("metric:order_count"));
        AuthorizedSchemaContext schema =
                schema(
                        chunk("metric:sales_amount", List.of("SEMANTIC_TERM")),
                        chunk("metric:order_count", List.of("EXACT_ASSET_ID")));

        assertThat(DeterministicQueryIrGrounder.ground(candidate, schema)).isSameAs(candidate);
    }

    @Test
    void narrowsModelLimitToAuthorizedMaximum() {
        QueryIr candidate = withLimit(candidate(List.of("metric:order_count")), 10_000);
        AuthorizedSchemaContext schema = schema(chunk("metric:order_count", List.of()));

        QueryIr grounded = DeterministicQueryIrGrounder.ground(candidate, schema);

        assertThat(grounded.limit()).isEqualTo(1_000);
        assertThat(grounded.metricIds()).isEqualTo(candidate.metricIds());
        assertThat(grounded.timeRange()).isEqualTo(candidate.timeRange());
    }

    private static QueryIr candidate(List<String> metricIds) {
        return new QueryIr(
                ContractVersions.V1,
                ContractVersions.V1,
                "query-1",
                "retail-sales-v1",
                metricIds,
                List.of("dimension:order_date"),
                List.of(),
                100,
                List.of("retail_sales"),
                new QueryIr.TimeRange(
                        "dimension:order_date",
                        LocalDate.of(2024, 1, 1),
                        LocalDate.of(2026, 7, 30),
                        "Asia/Shanghai",
                        QueryIr.TimeGranularity.MONTH),
                null,
                List.of(),
                null,
                new BigDecimal("0.80"),
                QueryIr.ClarificationState.REQUIRED,
                List.of(
                        new QueryIr.Ambiguity(
                                QueryIr.AmbiguityType.METRIC,
                                List.of("metric:sales_amount", "metric:order_count"))));
    }

    private static AuthorizedSchemaContext schema(RetrievedSchemaChunk... chunks) {
        return new AuthorizedSchemaContext(
                "retail-sales-v1",
                "1.0.0",
                "local-v3",
                "a".repeat(64),
                1_000,
                List.of(),
                List.of(chunks));
    }

    private static QueryIr withLimit(QueryIr candidate, int limit) {
        return new QueryIr(
                candidate.contractVersion(),
                candidate.irVersion(),
                candidate.queryId(),
                candidate.semanticModelVersion(),
                candidate.metricIds(),
                candidate.dimensionIds(),
                candidate.filters(),
                limit,
                candidate.domainIds(),
                candidate.timeRange(),
                candidate.comparison(),
                candidate.sorts(),
                candidate.topN(),
                candidate.confidence(),
                candidate.clarificationState(),
                candidate.ambiguities());
    }

    private static RetrievedSchemaChunk chunk(String assetId, List<String> reasons) {
        return new RetrievedSchemaChunk(
                assetId,
                "METRIC",
                "retail_sales",
                "dataset:sales_orders",
                null,
                "metric " + assetId,
                BigDecimal.ONE,
                reasons);
    }
}
