package com.huaweidb.testing;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class QuerySecurityFixtures {

    public static final String IR_HASH = "a".repeat(64);

    private QuerySecurityFixtures() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static QueryValidationResult validQuery() {
        return validQuery(null, List.of());
    }

    public static QueryValidationResult validQuery(
            QueryIr.Comparison comparison, List<QueryIr.QueryFilter> filters) {
        QueryIr ir =
                new QueryIr(
                        ContractVersions.V1,
                        ContractVersions.V1,
                        "query-1",
                        "retail-v1",
                        List.of("metric:sales"),
                        List.of("dimension:region"),
                        filters,
                        100,
                        List.of("retail"),
                        new QueryIr.TimeRange(
                                "dimension:order_date",
                                LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 1, 31),
                                "Asia/Shanghai",
                                QueryIr.TimeGranularity.MONTH),
                        comparison,
                        List.of(new QueryIr.QuerySort("metric:sales", QueryIr.SortDirection.DESC)),
                        10,
                        new BigDecimal("0.95"),
                        QueryIr.ClarificationState.READY,
                        List.of());
        return new QueryValidationResult(
                ContractVersions.V1,
                QueryValidationResult.Status.VALID,
                ir,
                IR_HASH,
                null,
                List.of("IR_VALID"),
                "retail-v1",
                "local-v3");
    }

    public static AuthorizedSemanticCatalog authorizedCatalog() {
        SemanticCatalog catalog =
                new SemanticCatalog(
                        ContractVersions.V1,
                        "retail-v1",
                        "1.0.0",
                        SemanticCatalog.PublicationStatus.PUBLISHED,
                        List.of(
                                new SemanticCatalog.Domain(
                                        "retail",
                                        "Retail",
                                        SemanticCatalog.Classification.INTERNAL,
                                        "owner")),
                        List.of(
                                new SemanticCatalog.Dataset(
                                        "dataset:orders",
                                        "retail",
                                        SemanticCatalog.DatasetType.FACT,
                                        "mysql.analytics.orders",
                                        SemanticCatalog.QualityStatus.VERIFIED,
                                        SemanticCatalog.RefreshStatus.CURRENT,
                                        SemanticCatalog.Classification.INTERNAL),
                                new SemanticCatalog.Dataset(
                                        "dataset:regions",
                                        "retail",
                                        SemanticCatalog.DatasetType.DIMENSION,
                                        "mysql.analytics.regions",
                                        SemanticCatalog.QualityStatus.VERIFIED,
                                        SemanticCatalog.RefreshStatus.CURRENT,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                field(
                                        "field:orders.ordered_at",
                                        "dataset:orders",
                                        "ordered_at",
                                        SemanticCatalog.DataType.TIMESTAMP),
                                field(
                                        "field:orders.amount",
                                        "dataset:orders",
                                        "amount",
                                        SemanticCatalog.DataType.DECIMAL),
                                field(
                                        "field:orders.region_id",
                                        "dataset:orders",
                                        "region_id",
                                        SemanticCatalog.DataType.INTEGER),
                                field(
                                        "field:regions.region_id",
                                        "dataset:regions",
                                        "region_id",
                                        SemanticCatalog.DataType.INTEGER),
                                field(
                                        "field:regions.region_code",
                                        "dataset:regions",
                                        "region_code",
                                        SemanticCatalog.DataType.STRING)),
                        List.of(
                                new SemanticCatalog.Metric(
                                        "metric:sales",
                                        "retail",
                                        "dataset:orders",
                                        "Sales",
                                        SemanticCatalog.DataType.DECIMAL,
                                        SemanticCatalog.MetricAggregation.SUM,
                                        "CNY",
                                        "dimension:order_date",
                                        List.of("dimension:order_date", "dimension:region"),
                                        List.of("dataset:orders"),
                                        "sales-root",
                                        List.of(
                                                new SemanticCatalog.FormulaNode(
                                                        "sales-field",
                                                        SemanticCatalog.FormulaNodeType.FIELD,
                                                        "field:orders.amount",
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null),
                                                new SemanticCatalog.FormulaNode(
                                                        "sales-root",
                                                        SemanticCatalog.FormulaNodeType.AGGREGATE,
                                                        null,
                                                        null,
                                                        null,
                                                        SemanticCatalog.AggregateFunction.SUM,
                                                        "sales-field",
                                                        null)),
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                new SemanticCatalog.Dimension(
                                        "dimension:order_date",
                                        "retail",
                                        "dataset:orders",
                                        "field:orders.ordered_at",
                                        "Order date",
                                        SemanticCatalog.DataType.TIMESTAMP,
                                        null,
                                        true,
                                        SemanticCatalog.Classification.INTERNAL),
                                new SemanticCatalog.Dimension(
                                        "dimension:region",
                                        "retail",
                                        "dataset:regions",
                                        "field:regions.region_code",
                                        "Region",
                                        SemanticCatalog.DataType.STRING,
                                        null,
                                        false,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(),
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
                        List.of("retail"),
                        List.of("metric:sales", "dimension:order_date", "dimension:region"),
                        List.of(
                                new PolicyDecision.RowFilter(
                                        "field:regions.region_code",
                                        PolicyDecision.FilterOperator.EQ,
                                        List.of("EAST"))),
                        List.of(
                                new PolicyDecision.ColumnMask(
                                        "field:regions.region_code",
                                        PolicyDecision.MaskType.LAST4)),
                        100L,
                        100_000L,
                        false,
                        false);
        return new AuthorizedSemanticCatalog(catalog, "local-v3", constraints);
    }

    private static SemanticCatalog.Field field(
            String id, String dataset, String column, SemanticCatalog.DataType dataType) {
        return new SemanticCatalog.Field(
                id, dataset, column, dataType, false, SemanticCatalog.Classification.INTERNAL);
    }
}
