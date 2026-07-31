package com.huaweidb.testing;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.securityregression.SecurityRegressionFixtures;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import java.util.ArrayList;
import java.util.List;

public final class GoldenQueryCatalogFixtures {

    public static final String POLICY_VERSION = "security-regression-v1";

    private GoldenQueryCatalogFixtures() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static AuthorizedSemanticCatalog authorizedCatalog(
            SecurityRegressionFixtures.ExpectedPolicy expectedPolicy) {
        PolicyDecision.DataConstraints constraints = constraints(expectedPolicy);
        return new AuthorizedSemanticCatalog(catalog(), POLICY_VERSION, constraints);
    }

    public static QueryValidationResult validRecordedIr(
            SecurityRegressionFixtures.GoldenCase fixture) {
        return new QueryValidationResult(
                ContractVersions.V1,
                QueryValidationResult.Status.VALID,
                fixture.recordedIr(),
                "a".repeat(64),
                null,
                List.of("IR_VALID"),
                fixture.recordedIr().semanticModelVersion(),
                POLICY_VERSION);
    }

    private static PolicyDecision.DataConstraints constraints(
            SecurityRegressionFixtures.ExpectedPolicy expected) {
        if (expected == null) {
            return new PolicyDecision.DataConstraints(
                    List.of("retail_sales"),
                    visibleAssets(),
                    List.of(),
                    List.of(),
                    100L,
                    100_000L,
                    false,
                    false);
        }
        List<PolicyDecision.RowFilter> rowFilters = new ArrayList<>();
        if (expected.rowFilterFieldId() != null) {
            rowFilters.add(
                    new PolicyDecision.RowFilter(
                            expected.rowFilterFieldId(),
                            PolicyDecision.FilterOperator.EQ,
                            expected.rowFilterValues()));
        }
        List<PolicyDecision.ColumnMask> columnMasks = new ArrayList<>();
        if (expected.maskFieldId() != null) {
            columnMasks.add(
                    new PolicyDecision.ColumnMask(
                            expected.maskFieldId(),
                            PolicyDecision.MaskType.valueOf(expected.maskType())));
        }
        return new PolicyDecision.DataConstraints(
                List.of("retail_sales"),
                visibleAssets(),
                rowFilters,
                columnMasks,
                expected.maxRows(),
                expected.maxCost(),
                expected.exportAllowed(),
                expected.shareAllowed());
    }

    private static List<String> visibleAssets() {
        return List.of(
                "domain:retail_sales",
                "metric:sales_amount",
                "metric:order_count",
                "dimension:order_date",
                "dimension:customer_region");
    }

    private static SemanticCatalog catalog() {
        return new SemanticCatalog(
                ContractVersions.V1,
                "retail-sales-v1",
                "1.0.0",
                SemanticCatalog.PublicationStatus.PUBLISHED,
                List.of(
                        new SemanticCatalog.Domain(
                                "retail_sales",
                                "Retail Sales",
                                SemanticCatalog.Classification.INTERNAL,
                                "fixture-owner")),
                List.of(
                        dataset(
                                "dataset:sales_orders",
                                SemanticCatalog.DatasetType.FACT,
                                "sales_orders"),
                        dataset(
                                "dataset:customers",
                                SemanticCatalog.DatasetType.DIMENSION,
                                "customers"),
                        dataset(
                                "dataset:regions",
                                SemanticCatalog.DatasetType.DIMENSION,
                                "regions")),
                List.of(
                        field(
                                "field:sales_orders.order_id",
                                "dataset:sales_orders",
                                "order_id",
                                SemanticCatalog.DataType.INTEGER),
                        field(
                                "field:sales_orders.customer_id",
                                "dataset:sales_orders",
                                "customer_id",
                                SemanticCatalog.DataType.INTEGER),
                        field(
                                "field:sales_orders.order_date",
                                "dataset:sales_orders",
                                "order_date",
                                SemanticCatalog.DataType.TIMESTAMP),
                        field(
                                "field:sales_orders.sales_amount",
                                "dataset:sales_orders",
                                "sales_amount",
                                SemanticCatalog.DataType.DECIMAL),
                        field(
                                "field:customers.customer_id",
                                "dataset:customers",
                                "customer_id",
                                SemanticCatalog.DataType.INTEGER),
                        field(
                                "field:customers.region_id",
                                "dataset:customers",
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
                        metric(
                                "metric:sales_amount",
                                SemanticCatalog.MetricAggregation.SUM,
                                SemanticCatalog.AggregateFunction.SUM,
                                "field:sales_orders.sales_amount"),
                        metric(
                                "metric:order_count",
                                SemanticCatalog.MetricAggregation.COUNT,
                                SemanticCatalog.AggregateFunction.COUNT,
                                "field:sales_orders.order_id")),
                List.of(
                        new SemanticCatalog.Dimension(
                                "dimension:order_date",
                                "retail_sales",
                                "dataset:sales_orders",
                                "field:sales_orders.order_date",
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
                                "Customer Region",
                                SemanticCatalog.DataType.STRING,
                                "enum:regions",
                                false,
                                SemanticCatalog.Classification.INTERNAL)),
                List.of(
                        new SemanticCatalog.EnumSetDefinition(
                                "enum:regions",
                                List.of(
                                        new SemanticCatalog.EnumValue("EAST", "East"),
                                        new SemanticCatalog.EnumValue("SOUTH", "South")))),
                List.of(),
                List.of(
                        new SemanticCatalog.Join(
                                "join:sales-orders-customers",
                                "dataset:sales_orders",
                                "field:sales_orders.customer_id",
                                "dataset:customers",
                                "field:customers.customer_id",
                                SemanticCatalog.JoinCardinality.MANY_TO_ONE),
                        new SemanticCatalog.Join(
                                "join:customers-regions",
                                "dataset:customers",
                                "field:customers.region_id",
                                "dataset:regions",
                                "field:regions.region_id",
                                SemanticCatalog.JoinCardinality.MANY_TO_ONE)));
    }

    private static SemanticCatalog.Dataset dataset(
            String id, SemanticCatalog.DatasetType type, String table) {
        return new SemanticCatalog.Dataset(
                id,
                "retail_sales",
                type,
                "mysql.dbgpt_retail_analytics." + table,
                SemanticCatalog.QualityStatus.VERIFIED,
                SemanticCatalog.RefreshStatus.CURRENT,
                SemanticCatalog.Classification.INTERNAL);
    }

    private static SemanticCatalog.Field field(
            String id, String datasetId, String column, SemanticCatalog.DataType dataType) {
        return new SemanticCatalog.Field(
                id, datasetId, column, dataType, false, SemanticCatalog.Classification.INTERNAL);
    }

    private static SemanticCatalog.Metric metric(
            String id,
            SemanticCatalog.MetricAggregation aggregation,
            SemanticCatalog.AggregateFunction function,
            String fieldId) {
        String prefix = id.substring(id.indexOf(':') + 1);
        String fieldNode = prefix + "-field";
        String rootNode = prefix + "-root";
        return new SemanticCatalog.Metric(
                id,
                "retail_sales",
                "dataset:sales_orders",
                id,
                SemanticCatalog.DataType.DECIMAL,
                aggregation,
                aggregation == SemanticCatalog.MetricAggregation.COUNT ? "count" : "CNY",
                "dimension:order_date",
                List.of("dimension:order_date", "dimension:customer_region"),
                List.of("dataset:sales_orders"),
                rootNode,
                List.of(
                        new SemanticCatalog.FormulaNode(
                                fieldNode,
                                SemanticCatalog.FormulaNodeType.FIELD,
                                fieldId,
                                null,
                                null,
                                null,
                                null,
                                null),
                        new SemanticCatalog.FormulaNode(
                                rootNode,
                                SemanticCatalog.FormulaNodeType.AGGREGATE,
                                null,
                                null,
                                null,
                                function,
                                fieldNode,
                                null)),
                SemanticCatalog.Classification.INTERNAL);
    }
}
