package com.huaweidb.semantic.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogUnavailableException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DefaultSemanticCatalogServiceTests {

    @Test
    void filtersCatalogBeforeReturningAssets() {
        SemanticCatalogRepository repository = ignored -> Optional.of(rawCatalog());
        DefaultSemanticCatalogService service =
                new DefaultSemanticCatalogService(
                        repository, new StubPolicyDecisionPoint(Set.of("metric:denied"), false));

        AuthorizedSemanticCatalog result =
                service.loadAuthorizedCatalog("retail-sales-v1", internalSubject(), request());

        assertThat(result.policyVersion()).isEqualTo("local-v2");
        assertThat(result.catalog().metrics())
                .extracting(SemanticCatalog.Metric::metricId)
                .containsExactly("metric:sales_amount")
                .doesNotContain("metric:gross_margin", "metric:denied");
        assertThat(result.catalog().dimensions())
                .extracting(SemanticCatalog.Dimension::dimensionId)
                .containsExactly("dimension:order_date")
                .doesNotContain("dimension:customer_tier");
        assertThat(result.catalog().terms())
                .extracting(SemanticCatalog.Term::assetId)
                .containsExactly("metric:sales_amount");
        assertThat(result.catalog().enumSets()).isEmpty();
    }

    @Test
    void makesMissingAndUnauthorizedCatalogIndistinguishable() {
        DefaultSemanticCatalogService missing =
                new DefaultSemanticCatalogService(
                        ignored -> Optional.empty(), new StubPolicyDecisionPoint(Set.of(), false));
        DefaultSemanticCatalogService denied =
                new DefaultSemanticCatalogService(
                        ignored -> Optional.of(rawCatalog()),
                        new StubPolicyDecisionPoint(Set.of(), true));

        assertThatThrownBy(
                        () ->
                                missing.loadAuthorizedCatalog(
                                        "unknown", internalSubject(), request()))
                .isExactlyInstanceOf(SemanticCatalogUnavailableException.class)
                .hasMessage("Semantic catalog is unavailable");
        assertThatThrownBy(
                        () ->
                                denied.loadAuthorizedCatalog(
                                        "retail-sales-v1", internalSubject(), request()))
                .isExactlyInstanceOf(SemanticCatalogUnavailableException.class)
                .hasMessage("Semantic catalog is unavailable");
    }

    private static SemanticCatalog rawCatalog() {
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
                                "owner")),
                List.of(dataset("dataset:orders"), dataset("dataset:customers")),
                List.of(
                        metric("metric:sales_amount", SemanticCatalog.Classification.INTERNAL),
                        metric("metric:denied", SemanticCatalog.Classification.INTERNAL),
                        metric("metric:gross_margin", SemanticCatalog.Classification.CONFIDENTIAL)),
                List.of(
                        dimension(
                                "dimension:order_date",
                                null,
                                SemanticCatalog.Classification.INTERNAL),
                        dimension(
                                "dimension:customer_tier",
                                "enum:customer_tier",
                                SemanticCatalog.Classification.CONFIDENTIAL)),
                List.of(
                        new SemanticCatalog.EnumSetDefinition(
                                "enum:customer_tier",
                                List.of(new SemanticCatalog.EnumValue("GOLD", "Gold")))),
                List.of(
                        new SemanticCatalog.Term("term:sales", "sales", "metric:sales_amount"),
                        new SemanticCatalog.Term("term:margin", "margin", "metric:gross_margin")),
                List.of());
    }

    private static SemanticCatalog.Dataset dataset(String id) {
        return new SemanticCatalog.Dataset(
                id,
                "retail_sales",
                SemanticCatalog.DatasetType.FACT,
                "mysql.retail." + id,
                SemanticCatalog.QualityStatus.VERIFIED,
                SemanticCatalog.RefreshStatus.CURRENT,
                SemanticCatalog.Classification.INTERNAL);
    }

    private static SemanticCatalog.Metric metric(
            String id, SemanticCatalog.Classification classification) {
        return new SemanticCatalog.Metric(
                id,
                "retail_sales",
                "dataset:orders",
                id,
                SemanticCatalog.DataType.DECIMAL,
                SemanticCatalog.MetricAggregation.SUM,
                "CNY",
                "dimension:order_date",
                List.of("dimension:order_date", "dimension:customer_tier"),
                List.of("dataset:orders"),
                "metric-root",
                List.of(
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
                                null)),
                classification);
    }

    private static SemanticCatalog.Dimension dimension(
            String id, String enumSetId, SemanticCatalog.Classification classification) {
        return new SemanticCatalog.Dimension(
                id,
                "retail_sales",
                "dataset:customers",
                "field:" + id,
                id,
                id.endsWith("order_date")
                        ? SemanticCatalog.DataType.TIMESTAMP
                        : SemanticCatalog.DataType.STRING,
                enumSetId,
                id.endsWith("order_date"),
                classification);
    }

    private static SubjectContext internalSubject() {
        return new SubjectContext(
                ContractVersions.V1,
                "subject-1",
                SubjectContext.SubjectType.USER,
                "org-1",
                List.of("SALES_ANALYST"),
                List.of(new SubjectContext.SubjectAttribute("data_clearance", "INTERNAL")),
                1L);
    }

    private static RequestContext request() {
        return new RequestContext(
                ContractVersions.V1,
                "request-1",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                Instant.EPOCH,
                null);
    }

    private static final class StubPolicyDecisionPoint implements PolicyDecisionPoint {

        private final Set<String> deniedResources;
        private final boolean denyDomain;

        private StubPolicyDecisionPoint(Set<String> deniedResources, boolean denyDomain) {
            this.deniedResources = Set.copyOf(deniedResources);
            this.denyDomain = denyDomain;
        }

        @Override
        public PolicyDecision evaluate(
                SubjectContext subject, PolicyTarget target, RequestContext requestContext) {
            boolean denied =
                    deniedResources.contains(target.resource().value())
                            || (denyDomain && "domain".equals(target.resource().type()));
            return new PolicyDecision(
                    ContractVersions.V1,
                    "decision-1",
                    denied ? PolicyDecision.Effect.DENY : PolicyDecision.Effect.ALLOW,
                    subject.subjectId(),
                    "local-v2",
                    List.of(denied ? "DENY" : "ALLOW"),
                    List.of(),
                    new PolicyDecision.DataConstraints(
                            denied ? List.of() : List.of("retail_sales"),
                            denied ? List.of() : List.of(target.resource().value()),
                            List.of(),
                            List.of(),
                            100L,
                            1000L,
                            false,
                            false));
        }

        @Override
        public void invalidateSubject(String subjectId) {
            // No cached state in this test double.
        }

        @Override
        public void invalidateAll() {
            // No cached state in this test double.
        }
    }
}
