package com.huaweidb.querycompiler;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.SemanticCatalog;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record QueryPlan(
        String queryId,
        String domainId,
        String semanticModelVersion,
        String semanticVersion,
        String policyVersion,
        String irHash,
        List<Dataset> datasets,
        List<Field> fields,
        List<Metric> metrics,
        List<Dimension> dimensions,
        List<Filter> filters,
        List<Join> joins,
        TimeWindow timeWindow,
        ComparisonWindow comparisonWindow,
        List<Sort> sorts,
        int requestedLimit,
        long maxRows,
        long maxCost,
        List<PolicyDecision.RowFilter> rowFilters,
        List<PolicyDecision.ColumnMask> columnMasks) {

    public QueryPlan {
        Objects.requireNonNull(queryId, "queryId");
        Objects.requireNonNull(domainId, "domainId");
        Objects.requireNonNull(semanticModelVersion, "semanticModelVersion");
        Objects.requireNonNull(semanticVersion, "semanticVersion");
        Objects.requireNonNull(policyVersion, "policyVersion");
        Objects.requireNonNull(irHash, "irHash");
        datasets = List.copyOf(Objects.requireNonNull(datasets, "datasets"));
        fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
        metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
        dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions"));
        filters = List.copyOf(Objects.requireNonNull(filters, "filters"));
        joins = List.copyOf(Objects.requireNonNull(joins, "joins"));
        Objects.requireNonNull(timeWindow, "timeWindow");
        sorts = List.copyOf(Objects.requireNonNull(sorts, "sorts"));
        rowFilters = List.copyOf(Objects.requireNonNull(rowFilters, "rowFilters"));
        columnMasks = List.copyOf(Objects.requireNonNull(columnMasks, "columnMasks"));
        if (requestedLimit < 1 || maxRows < 1 || maxCost < 1) {
            throw new IllegalArgumentException("Query limits must be positive");
        }
    }

    public record Dataset(String datasetId, PhysicalObjectName physicalObject) {
        public Dataset {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(physicalObject, "physicalObject");
        }
    }

    public record Field(
            String fieldId,
            String datasetId,
            String physicalColumn,
            SemanticCatalog.DataType dataType,
            boolean nullable) {
        public Field {
            Objects.requireNonNull(fieldId, "fieldId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(physicalColumn, "physicalColumn");
            Objects.requireNonNull(dataType, "dataType");
        }
    }

    public record Metric(
            String metricId,
            String datasetId,
            SemanticCatalog.DataType dataType,
            String rootFormulaNodeId,
            List<SemanticCatalog.FormulaNode> formulaNodes,
            boolean selected) {
        public Metric {
            Objects.requireNonNull(metricId, "metricId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(dataType, "dataType");
            Objects.requireNonNull(rootFormulaNodeId, "rootFormulaNodeId");
            formulaNodes = List.copyOf(Objects.requireNonNull(formulaNodes, "formulaNodes"));
        }
    }

    public record Dimension(
            String dimensionId,
            String fieldId,
            SemanticCatalog.DataType dataType,
            boolean timeDimension,
            boolean selected) {
        public Dimension {
            Objects.requireNonNull(dimensionId, "dimensionId");
            Objects.requireNonNull(fieldId, "fieldId");
            Objects.requireNonNull(dataType, "dataType");
        }
    }

    public record Filter(
            String dimensionId,
            String fieldId,
            QueryIr.FilterOperator operator,
            SemanticCatalog.DataType dataType,
            List<String> values) {
        public Filter {
            Objects.requireNonNull(dimensionId, "dimensionId");
            Objects.requireNonNull(fieldId, "fieldId");
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(dataType, "dataType");
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    public record Join(
            String joinId,
            String leftDatasetId,
            String leftFieldId,
            String rightDatasetId,
            String rightFieldId) {
        public Join {
            Objects.requireNonNull(joinId, "joinId");
            Objects.requireNonNull(leftDatasetId, "leftDatasetId");
            Objects.requireNonNull(leftFieldId, "leftFieldId");
            Objects.requireNonNull(rightDatasetId, "rightDatasetId");
            Objects.requireNonNull(rightFieldId, "rightFieldId");
        }
    }

    public record TimeWindow(
            String dimensionId,
            String fieldId,
            LocalDate startInclusive,
            LocalDate endExclusive,
            String timeZone,
            QueryIr.TimeGranularity granularity) {
        public TimeWindow {
            Objects.requireNonNull(dimensionId, "dimensionId");
            Objects.requireNonNull(fieldId, "fieldId");
            Objects.requireNonNull(startInclusive, "startInclusive");
            Objects.requireNonNull(endExclusive, "endExclusive");
            Objects.requireNonNull(timeZone, "timeZone");
            Objects.requireNonNull(granularity, "granularity");
        }
    }

    public record ComparisonWindow(
            QueryIr.ComparisonType type, LocalDate startInclusive, LocalDate endExclusive) {
        public ComparisonWindow {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(startInclusive, "startInclusive");
            Objects.requireNonNull(endExclusive, "endExclusive");
        }
    }

    public record Sort(String fieldId, QueryIr.SortDirection direction) {
        public Sort {
            Objects.requireNonNull(fieldId, "fieldId");
            Objects.requireNonNull(direction, "direction");
        }
    }
}
