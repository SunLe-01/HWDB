package com.huaweidb.semantic.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.List;
import org.junit.jupiter.api.Test;

class MetricFormulaValidatorTests {

    @Test
    void acceptsReachableNodeAndMetricDependencyDag() {
        SemanticCatalog.Metric base = aggregateMetric("metric:sales");
        SemanticCatalog.Metric derived =
                metric(
                        "metric:derived",
                        "derived-root",
                        List.of(
                                new SemanticCatalog.FormulaNode(
                                        "derived-root",
                                        SemanticCatalog.FormulaNodeType.METRIC,
                                        null,
                                        "metric:sales",
                                        null,
                                        null,
                                        null,
                                        null)));

        assertThat(MetricFormulaValidator.isValid(List.of(base, derived))).isTrue();
    }

    @Test
    void rejectsDanglingNodeAndUnreachableNode() {
        SemanticCatalog.Metric dangling =
                metric(
                        "metric:dangling",
                        "root",
                        List.of(binary("root", "missing", "constant"), constant("constant")));
        SemanticCatalog.Metric unreachable =
                metric("metric:unreachable", "root", List.of(constant("root"), constant("unused")));

        assertThat(MetricFormulaValidator.isValid(List.of(dangling))).isFalse();
        assertThat(MetricFormulaValidator.isValid(List.of(unreachable))).isFalse();
    }

    @Test
    void rejectsNodeAndCrossMetricCycles() {
        SemanticCatalog.Metric nodeCycle =
                metric(
                        "metric:node-cycle",
                        "root",
                        List.of(binary("root", "root", "constant"), constant("constant")));
        SemanticCatalog.Metric left = metricReference("metric:left", "metric:right");
        SemanticCatalog.Metric right = metricReference("metric:right", "metric:left");

        assertThat(MetricFormulaValidator.isValid(List.of(nodeCycle))).isFalse();
        assertThat(MetricFormulaValidator.isValid(List.of(left, right))).isFalse();
    }

    private static SemanticCatalog.Metric aggregateMetric(String id) {
        return metric(
                id,
                "root",
                List.of(
                        new SemanticCatalog.FormulaNode(
                                "field",
                                SemanticCatalog.FormulaNodeType.FIELD,
                                "field:orders.amount",
                                null,
                                null,
                                null,
                                null,
                                null),
                        new SemanticCatalog.FormulaNode(
                                "root",
                                SemanticCatalog.FormulaNodeType.AGGREGATE,
                                null,
                                null,
                                null,
                                SemanticCatalog.AggregateFunction.SUM,
                                "field",
                                null)));
    }

    private static SemanticCatalog.Metric metricReference(String id, String referenced) {
        return metric(
                id,
                "root",
                List.of(
                        new SemanticCatalog.FormulaNode(
                                "root",
                                SemanticCatalog.FormulaNodeType.METRIC,
                                null,
                                referenced,
                                null,
                                null,
                                null,
                                null)));
    }

    private static SemanticCatalog.FormulaNode binary(String id, String left, String right) {
        return new SemanticCatalog.FormulaNode(
                id, SemanticCatalog.FormulaNodeType.ADD, null, null, null, null, left, right);
    }

    private static SemanticCatalog.FormulaNode constant(String id) {
        return new SemanticCatalog.FormulaNode(
                id,
                SemanticCatalog.FormulaNodeType.CONSTANT,
                null,
                null,
                java.math.BigDecimal.ONE,
                null,
                null,
                null);
    }

    private static SemanticCatalog.Metric metric(
            String id, String root, List<SemanticCatalog.FormulaNode> nodes) {
        return new SemanticCatalog.Metric(
                id,
                "retail_sales",
                "dataset:orders",
                id,
                SemanticCatalog.DataType.DECIMAL,
                SemanticCatalog.MetricAggregation.DERIVED,
                "CNY",
                "dimension:order_date",
                List.of("dimension:order_date"),
                List.of("dataset:orders"),
                root,
                nodes,
                SemanticCatalog.Classification.INTERNAL);
    }
}
