package com.huaweidb.schema.internal;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import java.time.Instant;
import java.util.List;

public final class SchemaTestFixtures {

    private SchemaTestFixtures() {
        throw new UnsupportedOperationException("Test fixtures");
    }

    public static AuthorizedSemanticCatalog authorizedCatalog() {
        SemanticCatalog catalog =
                new SemanticCatalog(
                        ContractVersions.V1,
                        "retail-v1",
                        "1.2.0",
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
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                new SemanticCatalog.Field(
                                        "field:orders.amount",
                                        "dataset:orders",
                                        "amount",
                                        SemanticCatalog.DataType.DECIMAL,
                                        false,
                                        SemanticCatalog.Classification.INTERNAL),
                                new SemanticCatalog.Field(
                                        "field:orders.ordered_at",
                                        "dataset:orders",
                                        "ordered_at",
                                        SemanticCatalog.DataType.TIMESTAMP,
                                        false,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                new SemanticCatalog.Metric(
                                        "metric:sales",
                                        "retail",
                                        "dataset:orders",
                                        "Sales Amount",
                                        SemanticCatalog.DataType.DECIMAL,
                                        SemanticCatalog.MetricAggregation.SUM,
                                        "CNY",
                                        "dimension:ordered_at",
                                        List.of("dimension:ordered_at"),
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
                                        "dimension:ordered_at",
                                        "retail",
                                        "dataset:orders",
                                        "field:orders.ordered_at",
                                        "Order Date",
                                        SemanticCatalog.DataType.TIMESTAMP,
                                        null,
                                        true,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(),
                        List.of(new SemanticCatalog.Term("term:sales", "sales", "metric:sales")),
                        List.of());
        PolicyDecision.DataConstraints constraints =
                new PolicyDecision.DataConstraints(
                        List.of("retail"),
                        List.of("domain:retail", "metric:sales", "dimension:ordered_at"),
                        List.of(),
                        List.of(),
                        100L,
                        1000L,
                        false,
                        false);
        return new AuthorizedSemanticCatalog(catalog, "policy-v1", constraints);
    }

    public static SubjectContext admin() {
        return new SubjectContext(
                ContractVersions.V1,
                "admin-1",
                SubjectContext.SubjectType.USER,
                "org-1",
                List.of("DATA_ADMIN"),
                List.of(new SubjectContext.SubjectAttribute("data_clearance", "RESTRICTED")),
                1L);
    }

    public static RequestContext requestContext() {
        return new RequestContext(
                ContractVersions.V1,
                "request-1",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                Instant.EPOCH,
                null);
    }
}
