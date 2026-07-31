package com.huaweidb.semantic.internal;

import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class MetricFormulaValidator {

    private MetricFormulaValidator() {
        throw new UnsupportedOperationException("Utility class");
    }

    static boolean isValid(List<SemanticCatalog.Metric> metrics) {
        Map<String, SemanticCatalog.Metric> byId = new HashMap<>();
        for (SemanticCatalog.Metric metric : metrics) {
            if (byId.put(metric.metricId(), metric) != null || !validNodes(metric)) {
                return false;
            }
        }
        Map<String, Set<String>> dependencies = new HashMap<>();
        for (SemanticCatalog.Metric metric : metrics) {
            Set<String> referenced = new HashSet<>();
            metric.formulaNodes().stream()
                    .map(SemanticCatalog.FormulaNode::referencedMetricId)
                    .filter(java.util.Objects::nonNull)
                    .forEach(referenced::add);
            if (!byId.keySet().containsAll(referenced)) {
                return false;
            }
            dependencies.put(metric.metricId(), referenced);
        }
        return acyclic(dependencies);
    }

    private static boolean validNodes(SemanticCatalog.Metric metric) {
        Map<String, SemanticCatalog.FormulaNode> nodes = new HashMap<>();
        for (SemanticCatalog.FormulaNode node : metric.formulaNodes()) {
            if (nodes.put(node.nodeId(), node) != null || !validShape(node)) {
                return false;
            }
        }
        if (!nodes.containsKey(metric.rootFormulaNodeId())) {
            return false;
        }
        Set<String> visited = new HashSet<>();
        if (!visitNode(metric.rootFormulaNodeId(), nodes, new HashSet<>(), visited)) {
            return false;
        }
        return visited.size() == nodes.size();
    }

    private static boolean visitNode(
            String nodeId,
            Map<String, SemanticCatalog.FormulaNode> nodes,
            Set<String> visiting,
            Set<String> visited) {
        if (visited.contains(nodeId)) {
            return true;
        }
        SemanticCatalog.FormulaNode node = nodes.get(nodeId);
        if (node == null || !visiting.add(nodeId)) {
            return false;
        }
        if (node.leftNodeId() != null && !visitNode(node.leftNodeId(), nodes, visiting, visited)) {
            return false;
        }
        if (node.rightNodeId() != null
                && !visitNode(node.rightNodeId(), nodes, visiting, visited)) {
            return false;
        }
        visiting.remove(nodeId);
        visited.add(nodeId);
        return true;
    }

    private static boolean validShape(SemanticCatalog.FormulaNode node) {
        return switch (node.type()) {
            case FIELD ->
                    present(node.fieldId())
                            && node.referencedMetricId() == null
                            && node.constantValue() == null
                            && node.aggregateFunction() == null
                            && node.leftNodeId() == null
                            && node.rightNodeId() == null;
            case METRIC ->
                    present(node.referencedMetricId())
                            && node.fieldId() == null
                            && node.constantValue() == null
                            && node.aggregateFunction() == null
                            && node.leftNodeId() == null
                            && node.rightNodeId() == null;
            case CONSTANT ->
                    node.constantValue() != null
                            && node.fieldId() == null
                            && node.referencedMetricId() == null
                            && node.aggregateFunction() == null
                            && node.leftNodeId() == null
                            && node.rightNodeId() == null;
            case AGGREGATE ->
                    node.aggregateFunction() != null
                            && present(node.leftNodeId())
                            && node.rightNodeId() == null
                            && node.fieldId() == null
                            && node.referencedMetricId() == null
                            && node.constantValue() == null;
            case ADD, SUBTRACT, MULTIPLY, DIVIDE ->
                    present(node.leftNodeId())
                            && present(node.rightNodeId())
                            && node.fieldId() == null
                            && node.referencedMetricId() == null
                            && node.constantValue() == null
                            && node.aggregateFunction() == null;
        };
    }

    private static boolean acyclic(Map<String, Set<String>> dependencies) {
        Set<String> visited = new HashSet<>();
        for (String metricId : dependencies.keySet()) {
            if (!visitMetric(metricId, dependencies, new HashSet<>(), visited)) {
                return false;
            }
        }
        return true;
    }

    private static boolean visitMetric(
            String metricId,
            Map<String, Set<String>> dependencies,
            Set<String> visiting,
            Set<String> visited) {
        if (visited.contains(metricId)) {
            return true;
        }
        if (!visiting.add(metricId)) {
            return false;
        }
        for (String dependency : dependencies.getOrDefault(metricId, Set.of())) {
            if (!visitMetric(dependency, dependencies, visiting, visited)) {
                return false;
            }
        }
        visiting.remove(metricId);
        visited.add(metricId);
        return true;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
