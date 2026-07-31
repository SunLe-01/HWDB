package com.huaweidb.queryir.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class DeterministicQueryIrValidatorTests {

    private DeterministicQueryIrValidator validator;
    private SubjectContext subject;
    private RequestContext requestContext;

    @BeforeEach
    void setUp() {
        AuthorizedSemanticCatalog authorized = authorizedCatalog();
        SemanticCatalogService catalogService =
                (version, ignoredSubject, ignoredContext) -> authorized;
        validator =
                new DeterministicQueryIrValidator(
                        catalogService,
                        Validation.buildDefaultValidatorFactory().getValidator(),
                        new ObjectMapper(),
                        ignored -> java.util.Objects.requireNonNull(ignored));
        subject =
                new SubjectContext(
                        ContractVersions.V1,
                        "subject-1",
                        SubjectContext.SubjectType.USER,
                        "org-1",
                        List.of("SALES_ANALYST"),
                        List.of(new SubjectContext.SubjectAttribute("data_clearance", "INTERNAL")),
                        1L);
        requestContext =
                new RequestContext(
                        ContractVersions.V1,
                        "request-1",
                        "0123456789abcdef0123456789abcdef",
                        RequestContext.Caller.TEST,
                        "zh-CN",
                        Instant.EPOCH,
                        null);
    }

    @Test
    void normalizesEquivalentInputsToSameHash() {
        QueryIr first =
                candidate(
                        List.of("metric:sales_amount", "metric:order_count"),
                        List.of("dimension:customer_region", "dimension:order_date"),
                        List.of(
                                new QueryIr.QueryFilter(
                                        "dimension:customer_region",
                                        QueryIr.FilterOperator.IN,
                                        List.of("SOUTH", "EAST"))));
        QueryIr second =
                candidate(
                        List.of("metric:order_count", "metric:sales_amount"),
                        List.of("dimension:order_date", "dimension:customer_region"),
                        List.of(
                                new QueryIr.QueryFilter(
                                        "dimension:customer_region",
                                        QueryIr.FilterOperator.IN,
                                        List.of("EAST", "SOUTH"))));

        QueryValidationResult firstResult = validator.validate(first, subject, requestContext);
        QueryValidationResult secondResult = validator.validate(second, subject, requestContext);

        assertThat(firstResult.status()).isEqualTo(QueryValidationResult.Status.VALID);
        assertThat(secondResult.status()).isEqualTo(QueryValidationResult.Status.VALID);
        assertThat(firstResult.irHash()).isEqualTo(secondResult.irHash()).hasSize(64);
        assertThat(firstResult.normalizedIr().metricIds())
                .containsExactly("metric:order_count", "metric:sales_amount");
    }

    @Test
    void requiresExplicitTimeRange() {
        QueryIr candidate =
                withTime(candidate(List.of("metric:sales_amount"), List.of(), List.of()), null);

        QueryValidationResult result = validator.validate(candidate, subject, requestContext);

        assertThat(result.status()).isEqualTo(QueryValidationResult.Status.CLARIFICATION_REQUIRED);
        assertThat(result.reasonCodes()).containsExactly("TIME_RANGE_REQUIRED");
        assertThat(result.clarification().questions().getFirst().candidateIds())
                .containsExactly("dimension:order_date");
    }

    @Test
    void rejectsUnknownAssetWithoutDisclosingExistence() {
        QueryIr candidate = candidate(List.of("metric:unknown"), List.of(), List.of());

        QueryValidationResult result = validator.validate(candidate, subject, requestContext);

        assertThat(result.status()).isEqualTo(QueryValidationResult.Status.REJECTED);
        assertThat(result.reasonCodes()).containsExactly("ASSET_UNAVAILABLE");
    }

    @Test
    void rejectsInvalidEnum() {
        QueryIr invalidEnum =
                candidate(
                        List.of("metric:sales_amount"),
                        List.of("dimension:customer_region"),
                        List.of(
                                new QueryIr.QueryFilter(
                                        "dimension:customer_region",
                                        QueryIr.FilterOperator.EQ,
                                        List.of("UNKNOWN"))));

        assertThat(validator.validate(invalidEnum, subject, requestContext).reasonCodes())
                .containsExactly("FILTER_TYPE_INVALID");
    }

    @Test
    void acceptsPartialCalendarPeriods() {
        for (QueryIr.TimeGranularity granularity :
                List.of(
                        QueryIr.TimeGranularity.WEEK,
                        QueryIr.TimeGranularity.MONTH,
                        QueryIr.TimeGranularity.QUARTER,
                        QueryIr.TimeGranularity.YEAR)) {
            QueryIr partialPeriod =
                    withTime(
                            candidate(List.of("metric:sales_amount"), List.of(), List.of()),
                            new QueryIr.TimeRange(
                                    "dimension:order_date",
                                    LocalDate.of(2024, 1, 2),
                                    LocalDate.of(2026, 7, 30),
                                    "Asia/Shanghai",
                                    granularity));

            assertThat(validator.validate(partialPeriod, subject, requestContext).status())
                    .as("partial %s range", granularity)
                    .isEqualTo(QueryValidationResult.Status.VALID);
        }
    }

    @Test
    void rejectsReversedTimeRangeAndInvalidTimeZone() {
        QueryIr reversed =
                withTime(
                        candidate(List.of("metric:sales_amount"), List.of(), List.of()),
                        new QueryIr.TimeRange(
                                "dimension:order_date",
                                LocalDate.of(2026, 2, 1),
                                LocalDate.of(2026, 1, 31),
                                "Asia/Shanghai",
                                QueryIr.TimeGranularity.MONTH));
        QueryIr invalidTimeZone =
                withTime(
                        candidate(List.of("metric:sales_amount"), List.of(), List.of()),
                        new QueryIr.TimeRange(
                                "dimension:order_date",
                                LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 1, 31),
                                "Invalid/TimeZone",
                                QueryIr.TimeGranularity.MONTH));

        assertThat(validator.validate(reversed, subject, requestContext).reasonCodes())
                .containsExactly("TIME_RANGE_INVALID");
        assertThat(validator.validate(invalidTimeZone, subject, requestContext).reasonCodes())
                .containsExactly("TIME_RANGE_INVALID");
    }

    @Test
    void rejectsDisconnectedJoinAndPolicyLimit() {
        QueryIr disconnected =
                candidate(List.of("metric:sales_amount"), List.of("dimension:isolated"), List.of());
        QueryIr oversized =
                withLimit(candidate(List.of("metric:sales_amount"), List.of(), List.of()), 101);

        assertThat(validator.validate(disconnected, subject, requestContext).reasonCodes())
                .containsExactly("JOIN_PATH_UNAVAILABLE");
        assertThat(validator.validate(oversized, subject, requestContext).reasonCodes())
                .containsExactly("LIMIT_EXCEEDS_POLICY");
    }

    private static QueryIr candidate(
            List<String> metricIds, List<String> dimensionIds, List<QueryIr.QueryFilter> filters) {
        return new QueryIr(
                ContractVersions.V1,
                ContractVersions.V1,
                "query-1",
                "retail-sales-v1",
                metricIds,
                dimensionIds,
                filters,
                100,
                List.of("retail_sales"),
                new QueryIr.TimeRange(
                        "dimension:order_date",
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 1, 31),
                        "Asia/Shanghai",
                        QueryIr.TimeGranularity.MONTH),
                null,
                List.of(),
                null,
                new BigDecimal("0.90"),
                QueryIr.ClarificationState.READY,
                List.of());
    }

    private static QueryIr withTime(QueryIr source, QueryIr.TimeRange timeRange) {
        return copy(source, timeRange, source.limit());
    }

    private static QueryIr withLimit(QueryIr source, int limit) {
        return copy(source, source.timeRange(), limit);
    }

    private static QueryIr copy(QueryIr source, QueryIr.TimeRange timeRange, int limit) {
        return new QueryIr(
                source.contractVersion(),
                source.irVersion(),
                source.queryId(),
                source.semanticModelVersion(),
                source.metricIds(),
                source.dimensionIds(),
                source.filters(),
                limit,
                source.domainIds(),
                timeRange,
                source.comparison(),
                source.sorts(),
                source.topN(),
                source.confidence(),
                source.clarificationState(),
                source.ambiguities());
    }

    private static AuthorizedSemanticCatalog authorizedCatalog() {
        SemanticCatalog catalog =
                new SemanticCatalog(
                        ContractVersions.V1,
                        "retail-sales-v1",
                        "1.0.0",
                        SemanticCatalog.PublicationStatus.PUBLISHED,
                        List.of(
                                new SemanticCatalog.Domain(
                                        "retail_sales",
                                        "Retail Sales",
                                        SemanticCatalog.Classification.INTERNAL,
                                        "owner")),
                        List.of(
                                dataset("dataset:orders"),
                                dataset("dataset:regions"),
                                dataset("dataset:isolated")),
                        List.of(metric("metric:sales_amount"), metric("metric:order_count")),
                        List.of(
                                new SemanticCatalog.Dimension(
                                        "dimension:order_date",
                                        "retail_sales",
                                        "dataset:orders",
                                        "field:orders.ordered_at",
                                        "Order Date",
                                        SemanticCatalog.DataType.TIMESTAMP,
                                        null,
                                        true,
                                        SemanticCatalog.Classification.INTERNAL),
                                new SemanticCatalog.Dimension(
                                        "dimension:customer_region",
                                        "retail_sales",
                                        "dataset:regions",
                                        "field:regions.region_code",
                                        "Region",
                                        SemanticCatalog.DataType.STRING,
                                        "enum:region",
                                        false,
                                        SemanticCatalog.Classification.INTERNAL),
                                new SemanticCatalog.Dimension(
                                        "dimension:isolated",
                                        "retail_sales",
                                        "dataset:isolated",
                                        "field:isolated.value",
                                        "Isolated",
                                        SemanticCatalog.DataType.STRING,
                                        null,
                                        false,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                new SemanticCatalog.EnumSetDefinition(
                                        "enum:region",
                                        List.of(
                                                new SemanticCatalog.EnumValue("EAST", "East"),
                                                new SemanticCatalog.EnumValue("SOUTH", "South")))),
                        List.of(),
                        List.of(
                                new SemanticCatalog.Join(
                                        "join:orders-regions",
                                        "dataset:orders",
                                        "field:orders.region_id",
                                        "dataset:regions",
                                        "field:regions.region_id",
                                        SemanticCatalog.JoinCardinality.MANY_TO_ONE)));
        PolicyDecision.DataConstraints constraints =
                new PolicyDecision.DataConstraints(
                        List.of("retail_sales"),
                        List.of("domain:retail_sales"),
                        List.of(),
                        List.of(),
                        100L,
                        1000L,
                        false,
                        false);
        return new AuthorizedSemanticCatalog(catalog, "local-v2", constraints);
    }

    private static SemanticCatalog.Metric metric(String metricId) {
        return new SemanticCatalog.Metric(
                metricId,
                "retail_sales",
                "dataset:orders",
                metricId,
                SemanticCatalog.DataType.DECIMAL,
                SemanticCatalog.MetricAggregation.SUM,
                "CNY",
                "dimension:order_date",
                List.of("dimension:order_date", "dimension:customer_region", "dimension:isolated"),
                List.of("dataset:orders"),
                "metric-root",
                formulaNodes(),
                SemanticCatalog.Classification.INTERNAL);
    }

    private static List<SemanticCatalog.FormulaNode> formulaNodes() {
        return List.of(
                new SemanticCatalog.FormulaNode(
                        "metric-field",
                        SemanticCatalog.FormulaNodeType.FIELD,
                        "field:orders.amount",
                        null,
                        null,
                        null,
                        null,
                        null),
                new SemanticCatalog.FormulaNode(
                        "metric-root",
                        SemanticCatalog.FormulaNodeType.AGGREGATE,
                        null,
                        null,
                        null,
                        SemanticCatalog.AggregateFunction.SUM,
                        "metric-field",
                        null));
    }

    private static SemanticCatalog.Dataset dataset(String datasetId) {
        return new SemanticCatalog.Dataset(
                datasetId,
                "retail_sales",
                SemanticCatalog.DatasetType.FACT,
                "mysql.retail." + datasetId,
                SemanticCatalog.QualityStatus.VERIFIED,
                SemanticCatalog.RefreshStatus.CURRENT,
                SemanticCatalog.Classification.INTERNAL);
    }
}
