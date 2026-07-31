package com.huaweidb.querycompiler.internal;

import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.PhysicalObjectName;
import com.huaweidb.querycompiler.QueryCompilation;
import com.huaweidb.querycompiler.QueryCompilationException;
import com.huaweidb.querycompiler.QueryCompiler;
import com.huaweidb.querycompiler.QueryPlan;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.JoinGraph;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.JoinConditionType;
import org.apache.calcite.sql.JoinType;
import org.apache.calcite.sql.SqlBasicTypeNameSpec;
import org.apache.calcite.sql.SqlDataTypeSpec;
import org.apache.calcite.sql.SqlDynamicParam;
import org.apache.calcite.sql.SqlFunction;
import org.apache.calcite.sql.SqlFunctionCategory;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlLiteral;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.SqlSelectKeyword;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.fun.SqlCase;
import org.apache.calcite.sql.fun.SqlStdOperatorTable;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.type.SqlTypeName;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.springframework.stereotype.Service;

@Service
public final class DeterministicQueryCompiler implements QueryCompiler {

    private static final SqlParserPos POS = SqlParserPos.ZERO;
    private static final SqlParser.Config PARSER_CONFIG =
            SqlParser.config()
                    .withLex(Lex.MYSQL)
                    .withConformance(SqlConformanceEnum.MYSQL_5)
                    .withIdentifierMaxLength(256);

    @Override
    public QueryCompilation compile(
            QueryValidationResult validation, AuthorizedSemanticCatalog authorizedCatalog) {
        requireMatchingValidation(validation, authorizedCatalog);
        QueryPlan plan = buildPlan(validation, authorizedCatalog);
        return new QueryCompilation(plan, compilePlan(plan));
    }

    private static void requireMatchingValidation(
            QueryValidationResult validation, AuthorizedSemanticCatalog authorized) {
        if (validation == null
                || validation.status() != QueryValidationResult.Status.VALID
                || validation.normalizedIr() == null
                || validation.irHash() == null) {
            throw new QueryCompilationException(
                    QueryCompilationException.Reason.VALIDATED_IR_REQUIRED);
        }
        if (authorized == null
                || !validation
                        .semanticModelVersion()
                        .equals(authorized.catalog().semanticModelVersion())
                || !validation
                        .normalizedIr()
                        .semanticModelVersion()
                        .equals(authorized.catalog().semanticModelVersion())
                || !Objects.equals(validation.policyVersion(), authorized.policyVersion())) {
            throw new QueryCompilationException(
                    QueryCompilationException.Reason.VALIDATION_CONTEXT_MISMATCH);
        }
    }

    private static QueryPlan buildPlan(
            QueryValidationResult validation, AuthorizedSemanticCatalog authorized) {
        QueryIr ir = validation.normalizedIr();
        SemanticCatalog catalog = authorized.catalog();
        try {
            Map<String, SemanticCatalog.Dataset> datasets = uniqueDatasets(catalog);
            Map<String, SemanticCatalog.Field> fields = uniqueFields(catalog);
            Map<String, SemanticCatalog.Metric> metrics = uniqueMetrics(catalog);
            Map<String, SemanticCatalog.Dimension> dimensions = uniqueDimensions(catalog);

            LinkedHashSet<String> metricIds = new LinkedHashSet<>();
            for (String metricId : ir.metricIds()) {
                collectMetricClosure(metricId, metrics, metricIds, new HashSet<>());
            }
            Set<String> selectedMetricIds = Set.copyOf(ir.metricIds());

            LinkedHashSet<String> dimensionIds = new LinkedHashSet<>(ir.dimensionIds());
            ir.filters().stream().map(QueryIr.QueryFilter::fieldId).forEach(dimensionIds::add);
            dimensionIds.add(ir.timeRange().fieldId());
            requireAll(dimensions, dimensionIds);

            LinkedHashSet<String> requiredFieldIds = new LinkedHashSet<>();
            LinkedHashSet<String> requiredDatasetIds = new LinkedHashSet<>();
            for (String metricId : metricIds) {
                SemanticCatalog.Metric metric = required(metrics, metricId);
                requiredDatasetIds.addAll(metric.requiredDatasetIds());
                metric.formulaNodes().stream()
                        .map(SemanticCatalog.FormulaNode::fieldId)
                        .filter(Objects::nonNull)
                        .forEach(requiredFieldIds::add);
            }
            for (String dimensionId : dimensionIds) {
                SemanticCatalog.Dimension dimension = required(dimensions, dimensionId);
                requiredFieldIds.add(dimension.fieldId());
                requiredDatasetIds.add(dimension.datasetId());
            }
            for (PolicyDecision.RowFilter rowFilter : authorized.dataConstraints().rowFilters()) {
                SemanticCatalog.Field field = fields.get(rowFilter.fieldId());
                if (field == null) {
                    throw unavailable();
                }
                requiredFieldIds.add(field.fieldId());
                requiredDatasetIds.add(field.datasetId());
            }
            requireAll(datasets, requiredDatasetIds);
            requireAll(fields, requiredFieldIds);

            JoinGraph.JoinPath path =
                    new JoinGraph(catalog)
                            .resolve(requiredDatasetIds)
                            .orElseThrow(
                                    () ->
                                            new QueryCompilationException(
                                                    QueryCompilationException.Reason
                                                            .JOIN_PATH_UNAVAILABLE));
            for (SemanticCatalog.Join join : path.joins()) {
                requiredDatasetIds.add(join.leftDatasetId());
                requiredDatasetIds.add(join.rightDatasetId());
                requiredFieldIds.add(join.leftFieldId());
                requiredFieldIds.add(join.rightFieldId());
            }
            requireAll(fields, requiredFieldIds);

            QueryPlan.TimeWindow timeWindow = timeWindow(ir, dimensions);
            return new QueryPlan(
                    ir.queryId(),
                    ir.domainIds().getFirst(),
                    ir.semanticModelVersion(),
                    catalog.semanticVersion(),
                    authorized.policyVersion(),
                    validation.irHash(),
                    requiredDatasetIds.stream()
                            .sorted()
                            .map(id -> dataset(required(datasets, id)))
                            .toList(),
                    requiredFieldIds.stream()
                            .sorted()
                            .map(id -> field(required(fields, id)))
                            .toList(),
                    metricIds.stream()
                            .sorted()
                            .map(
                                    id -> {
                                        SemanticCatalog.Metric metric = required(metrics, id);
                                        return new QueryPlan.Metric(
                                                id,
                                                metric.datasetId(),
                                                metric.dataType(),
                                                metric.rootFormulaNodeId(),
                                                metric.formulaNodes(),
                                                selectedMetricIds.contains(id));
                                    })
                            .toList(),
                    dimensionIds.stream()
                            .sorted()
                            .map(
                                    id -> {
                                        SemanticCatalog.Dimension dimension =
                                                required(dimensions, id);
                                        return new QueryPlan.Dimension(
                                                id,
                                                dimension.fieldId(),
                                                dimension.dataType(),
                                                dimension.timeDimension(),
                                                ir.dimensionIds().contains(id));
                                    })
                            .toList(),
                    ir.filters().stream()
                            .map(
                                    filter -> {
                                        SemanticCatalog.Dimension dimension =
                                                required(dimensions, filter.fieldId());
                                        return new QueryPlan.Filter(
                                                filter.fieldId(),
                                                dimension.fieldId(),
                                                filter.operator(),
                                                dimension.dataType(),
                                                filter.values());
                                    })
                            .toList(),
                    path.joins().stream()
                            .map(
                                    join ->
                                            new QueryPlan.Join(
                                                    join.joinId(),
                                                    join.leftDatasetId(),
                                                    join.leftFieldId(),
                                                    join.rightDatasetId(),
                                                    join.rightFieldId()))
                            .toList(),
                    timeWindow,
                    comparisonWindow(ir, timeWindow),
                    ir.sorts().stream()
                            .map(sort -> new QueryPlan.Sort(sort.fieldId(), sort.direction()))
                            .toList(),
                    ir.topN() == null ? ir.limit() : ir.topN(),
                    authorized.dataConstraints().maxRows(),
                    authorized.dataConstraints().maxCost(),
                    authorized.dataConstraints().rowFilters(),
                    authorized.dataConstraints().columnMasks());
        } catch (QueryCompilationException exception) {
            throw exception;
        } catch (IllegalArgumentException exception) {
            throw new QueryCompilationException(
                    QueryCompilationException.Reason.ALLOWLIST_OBJECT_UNAVAILABLE, exception);
        }
    }

    private static CompiledQuery compilePlan(QueryPlan plan) {
        try {
            CompilationContext context = new CompilationContext(plan);
            SqlSelect select = context.buildSelect();
            String sql = select.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
            SqlNode reparsed = SqlParser.create(sql, PARSER_CONFIG).parseStmt();
            SqlSelect canonical = requireSelect(reparsed);
            String canonicalSql = canonical.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
            long expectedCost =
                    Math.min(
                            plan.maxCost(),
                            plan.datasets().size() * 1_000L
                                    + plan.metrics().size() * 500L
                                    + plan.filters().size() * 100L);
            return new CompiledQuery(
                    plan.queryId(),
                    plan.domainId(),
                    plan.semanticModelVersion(),
                    plan.semanticVersion(),
                    plan.policyVersion(),
                    plan.irHash(),
                    sha256(canonicalSql),
                    canonicalSql,
                    context.parameters(),
                    context.referencedTables(),
                    context.referencedColumns(),
                    context.allowedFunctions(),
                    Math.max(1, expectedCost),
                    Math.min(plan.requestedLimit(), plan.maxRows()));
        } catch (SqlParseException exception) {
            throw new QueryCompilationException(
                    QueryCompilationException.Reason.GENERATED_SQL_INVALID, exception);
        }
    }

    private static SqlSelect requireSelect(SqlNode node) {
        if (node instanceof SqlSelect select) {
            return select;
        }
        if (node instanceof SqlOrderBy orderBy && orderBy.query instanceof SqlSelect select) {
            select.setOrderBy(orderBy.orderList);
            select.setOffset(orderBy.offset);
            select.setFetch(orderBy.fetch);
            return select;
        }
        throw new QueryCompilationException(QueryCompilationException.Reason.GENERATED_SQL_INVALID);
    }

    private static QueryPlan.TimeWindow timeWindow(
            QueryIr ir, Map<String, SemanticCatalog.Dimension> dimensions) {
        SemanticCatalog.Dimension dimension = required(dimensions, ir.timeRange().fieldId());
        return new QueryPlan.TimeWindow(
                dimension.dimensionId(),
                dimension.fieldId(),
                ir.timeRange().start(),
                ir.timeRange().end().plusDays(1),
                ir.timeRange().timeZone(),
                ir.timeRange().granularity());
    }

    private static QueryPlan.ComparisonWindow comparisonWindow(
            QueryIr ir, QueryPlan.TimeWindow current) {
        if (ir.comparison() == null) {
            return null;
        }
        int offset = ir.comparison().offset();
        LocalDate start;
        LocalDate end;
        if (ir.comparison().type() == QueryIr.ComparisonType.YEAR_OVER_YEAR) {
            start = current.startInclusive().minusYears(offset);
            end = current.endExclusive().minusYears(offset);
        } else {
            start = shift(current.startInclusive(), current.granularity(), -offset);
            end = shift(current.endExclusive(), current.granularity(), -offset);
        }
        return new QueryPlan.ComparisonWindow(ir.comparison().type(), start, end);
    }

    private static LocalDate shift(
            LocalDate value, QueryIr.TimeGranularity granularity, int count) {
        return switch (granularity) {
            case DAY -> value.plusDays(count);
            case WEEK -> value.plusWeeks(count);
            case MONTH -> value.plusMonths(count);
            case QUARTER -> value.plusMonths(count * 3L);
            case YEAR -> value.plusYears(count);
        };
    }

    private static void collectMetricClosure(
            String metricId,
            Map<String, SemanticCatalog.Metric> metrics,
            Set<String> result,
            Set<String> visiting) {
        SemanticCatalog.Metric metric = required(metrics, metricId);
        if (result.contains(metricId)) {
            return;
        }
        if (!visiting.add(metricId)) {
            throw new QueryCompilationException(QueryCompilationException.Reason.FORMULA_INVALID);
        }
        metric.formulaNodes().stream()
                .map(SemanticCatalog.FormulaNode::referencedMetricId)
                .filter(Objects::nonNull)
                .sorted()
                .forEach(reference -> collectMetricClosure(reference, metrics, result, visiting));
        visiting.remove(metricId);
        result.add(metricId);
    }

    private static Map<String, SemanticCatalog.Dataset> uniqueDatasets(SemanticCatalog catalog) {
        return unique(catalog.datasets(), SemanticCatalog.Dataset::datasetId);
    }

    private static Map<String, SemanticCatalog.Field> uniqueFields(SemanticCatalog catalog) {
        return unique(catalog.fields(), SemanticCatalog.Field::fieldId);
    }

    private static Map<String, SemanticCatalog.Metric> uniqueMetrics(SemanticCatalog catalog) {
        return unique(catalog.metrics(), SemanticCatalog.Metric::metricId);
    }

    private static Map<String, SemanticCatalog.Dimension> uniqueDimensions(
            SemanticCatalog catalog) {
        return unique(catalog.dimensions(), SemanticCatalog.Dimension::dimensionId);
    }

    private static <T> Map<String, T> unique(
            List<T> values, java.util.function.Function<T, String> keyFunction) {
        LinkedHashMap<String, T> result = new LinkedHashMap<>();
        for (T value : values) {
            if (result.putIfAbsent(keyFunction.apply(value), value) != null) {
                throw unavailable();
            }
        }
        return Map.copyOf(result);
    }

    private static <T> void requireAll(Map<String, T> available, Iterable<String> required) {
        for (String id : required) {
            required(available, id);
        }
    }

    private static <T> T required(Map<String, T> available, String id) {
        T value = available.get(id);
        if (value == null) {
            throw unavailable();
        }
        return value;
    }

    private static QueryCompilationException unavailable() {
        return new QueryCompilationException(
                QueryCompilationException.Reason.ALLOWLIST_OBJECT_UNAVAILABLE);
    }

    private static QueryPlan.Dataset dataset(SemanticCatalog.Dataset dataset) {
        return new QueryPlan.Dataset(
                dataset.datasetId(), PhysicalObjectName.parse(dataset.physicalObject()));
    }

    private static QueryPlan.Field field(SemanticCatalog.Field field) {
        return new QueryPlan.Field(
                field.fieldId(),
                field.datasetId(),
                field.physicalColumn(),
                field.dataType(),
                field.nullable());
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static final class CompilationContext {

        private final QueryPlan plan;
        private final Map<String, QueryPlan.Dataset> datasets;
        private final Map<String, QueryPlan.Field> fields;
        private final Map<String, QueryPlan.Metric> metrics;
        private final Map<String, String> aliases;
        private final List<ExecuteApprovedQuery.QueryParameter> parameters = new ArrayList<>();
        private final Set<String> referencedColumns = new TreeSet<>();
        private final Set<String> functions = new TreeSet<>();

        private CompilationContext(QueryPlan plan) {
            this.plan = plan;
            datasets = index(plan.datasets(), QueryPlan.Dataset::datasetId);
            fields = index(plan.fields(), QueryPlan.Field::fieldId);
            metrics = index(plan.metrics(), QueryPlan.Metric::metricId);
            aliases = new HashMap<>();
            for (int index = 0; index < plan.datasets().size(); index++) {
                aliases.put(plan.datasets().get(index).datasetId(), "t" + index);
            }
        }

        private SqlSelect buildSelect() {
            List<SqlNode> selectNodes = new ArrayList<>();
            List<SqlNode> groupNodes = new ArrayList<>();
            plan.dimensions().stream()
                    .filter(QueryPlan.Dimension::selected)
                    .sorted(Comparator.comparing(QueryPlan.Dimension::dimensionId))
                    .forEach(
                            dimension -> {
                                SqlNode expression = dimensionExpression(dimension);
                                selectNodes.add(alias(expression, dimension.dimensionId()));
                                groupNodes.add(expression);
                            });

            plan.metrics().stream()
                    .filter(QueryPlan.Metric::selected)
                    .sorted(Comparator.comparing(QueryPlan.Metric::metricId))
                    .forEach(
                            metric -> {
                                SqlNode current =
                                        formula(
                                                metric.metricId(),
                                                plan.comparisonWindow() == null
                                                        ? null
                                                        : new Period(
                                                                plan.timeWindow().startInclusive(),
                                                                plan.timeWindow().endExclusive()),
                                                new HashSet<>());
                                selectNodes.add(alias(current, metric.metricId()));
                                if (plan.comparisonWindow() != null) {
                                    SqlNode comparison =
                                            formula(
                                                    metric.metricId(),
                                                    new Period(
                                                            plan.comparisonWindow()
                                                                    .startInclusive(),
                                                            plan.comparisonWindow().endExclusive()),
                                                    new HashSet<>());
                                    selectNodes.add(
                                            alias(comparison, metric.metricId() + ":comparison"));
                                }
                            });

            SqlNode where = null;
            for (QueryPlan.Filter filter : plan.filters()) {
                where = and(where, filterPredicate(filter));
            }
            List<SqlNode> orderNodes =
                    plan.sorts().stream()
                            .map(
                                    sort -> {
                                        SqlNode identifier = identifier(sort.fieldId());
                                        if (sort.direction() == QueryIr.SortDirection.ASC) {
                                            return identifier;
                                        }
                                        return (SqlNode)
                                                SqlStdOperatorTable.DESC.createCall(
                                                        POS, identifier);
                                    })
                            .toList();
            long limit = Math.min(plan.requestedLimit(), plan.maxRows());
            return new SqlSelect(
                    POS,
                    SqlNodeList.EMPTY,
                    new SqlNodeList(selectNodes, POS),
                    from(),
                    where,
                    new SqlNodeList(groupNodes, POS),
                    null,
                    SqlNodeList.EMPTY,
                    null,
                    new SqlNodeList(orderNodes, POS),
                    null,
                    SqlLiteral.createExactNumeric(Long.toString(limit), POS),
                    SqlNodeList.EMPTY);
        }

        private SqlNode from() {
            String root =
                    plan.metrics().stream()
                            .filter(QueryPlan.Metric::selected)
                            .map(QueryPlan.Metric::datasetId)
                            .sorted()
                            .findFirst()
                            .orElse(plan.datasets().getFirst().datasetId());
            SqlNode from = table(root);
            Set<String> connected = new HashSet<>();
            connected.add(root);
            List<QueryPlan.Join> remaining = new ArrayList<>(plan.joins());
            while (!remaining.isEmpty()) {
                boolean progressed = false;
                for (var iterator = remaining.iterator(); iterator.hasNext(); ) {
                    QueryPlan.Join join = iterator.next();
                    boolean leftConnected = connected.contains(join.leftDatasetId());
                    boolean rightConnected = connected.contains(join.rightDatasetId());
                    if (leftConnected == rightConnected) {
                        continue;
                    }
                    String next = leftConnected ? join.rightDatasetId() : join.leftDatasetId();
                    SqlNode condition =
                            SqlStdOperatorTable.EQUALS.createCall(
                                    POS, column(join.leftFieldId()), column(join.rightFieldId()));
                    from =
                            new SqlJoin(
                                    POS,
                                    from,
                                    SqlLiteral.createBoolean(false, POS),
                                    SqlLiteral.createSymbol(JoinType.INNER, POS),
                                    table(next),
                                    SqlLiteral.createSymbol(JoinConditionType.ON, POS),
                                    condition);
                    connected.add(next);
                    iterator.remove();
                    progressed = true;
                }
                if (!progressed) {
                    throw new QueryCompilationException(
                            QueryCompilationException.Reason.JOIN_PATH_UNAVAILABLE);
                }
            }
            if (connected.size() != plan.datasets().size()) {
                throw new QueryCompilationException(
                        QueryCompilationException.Reason.JOIN_PATH_UNAVAILABLE);
            }
            return from;
        }

        private SqlNode table(String datasetId) {
            QueryPlan.Dataset dataset = required(datasets, datasetId);
            return alias(
                    new SqlIdentifier(dataset.physicalObject().sqlIdentifierParts(), POS),
                    aliases.get(datasetId));
        }

        private SqlNode formula(String metricId, Period period, Set<String> visiting) {
            if (!visiting.add(metricId)) {
                throw new QueryCompilationException(
                        QueryCompilationException.Reason.FORMULA_INVALID);
            }
            QueryPlan.Metric metric = required(metrics, metricId);
            Map<String, SemanticCatalog.FormulaNode> nodes =
                    index(metric.formulaNodes(), SemanticCatalog.FormulaNode::nodeId);
            SqlNode result =
                    formulaNode(
                            required(nodes, metric.rootFormulaNodeId()), nodes, period, visiting);
            visiting.remove(metricId);
            return result;
        }

        private SqlNode formulaNode(
                SemanticCatalog.FormulaNode node,
                Map<String, SemanticCatalog.FormulaNode> nodes,
                Period period,
                Set<String> visiting) {
            return switch (node.type()) {
                case FIELD -> column(node.fieldId());
                case METRIC -> formula(node.referencedMetricId(), period, visiting);
                case CONSTANT ->
                        SqlLiteral.createExactNumeric(
                                requiredConstant(node.constantValue()).toPlainString(), POS);
                case AGGREGATE -> aggregate(node, nodes, period, visiting);
                case ADD -> binary(SqlStdOperatorTable.PLUS, node, nodes, period, visiting);
                case SUBTRACT -> binary(SqlStdOperatorTable.MINUS, node, nodes, period, visiting);
                case MULTIPLY ->
                        binary(SqlStdOperatorTable.MULTIPLY, node, nodes, period, visiting);
                case DIVIDE -> {
                    SqlNode left = child(node.leftNodeId(), nodes, period, visiting);
                    SqlNode right = child(node.rightNodeId(), nodes, period, visiting);
                    yield SqlStdOperatorTable.DIVIDE.createCall(
                            POS,
                            left,
                            function("NULLIF", right, SqlLiteral.createExactNumeric("0", POS)));
                }
            };
        }

        private SqlNode aggregate(
                SemanticCatalog.FormulaNode node,
                Map<String, SemanticCatalog.FormulaNode> nodes,
                Period period,
                Set<String> visiting) {
            SqlNode value = child(node.leftNodeId(), nodes, null, visiting);
            if (period != null) {
                value =
                        new SqlCase(
                                POS,
                                null,
                                new SqlNodeList(List.of(periodPredicate(period)), POS),
                                new SqlNodeList(List.of(value), POS),
                                SqlLiteral.createNull(POS));
            }
            return switch (node.aggregateFunction()) {
                case SUM -> aggregateCall(SqlStdOperatorTable.SUM, "SUM", value);
                case COUNT -> aggregateCall(SqlStdOperatorTable.COUNT, "COUNT", value);
                case COUNT_DISTINCT -> {
                    functions.add("COUNT");
                    yield SqlStdOperatorTable.COUNT.createCall(
                            SqlLiteral.createSymbol(SqlSelectKeyword.DISTINCT, POS), POS, value);
                }
                case AVERAGE -> aggregateCall(SqlStdOperatorTable.AVG, "AVG", value);
                case null ->
                        throw new QueryCompilationException(
                                QueryCompilationException.Reason.FORMULA_INVALID);
            };
        }

        private SqlNode aggregateCall(
                org.apache.calcite.sql.SqlAggFunction function, String name, SqlNode value) {
            functions.add(name);
            return function.createCall(POS, value);
        }

        private SqlNode binary(
                org.apache.calcite.sql.SqlBinaryOperator operator,
                SemanticCatalog.FormulaNode node,
                Map<String, SemanticCatalog.FormulaNode> nodes,
                Period period,
                Set<String> visiting) {
            return operator.createCall(
                    POS,
                    child(node.leftNodeId(), nodes, period, visiting),
                    child(node.rightNodeId(), nodes, period, visiting));
        }

        private SqlNode child(
                String nodeId,
                Map<String, SemanticCatalog.FormulaNode> nodes,
                Period period,
                Set<String> visiting) {
            if (nodeId == null) {
                throw new QueryCompilationException(
                        QueryCompilationException.Reason.FORMULA_INVALID);
            }
            return formulaNode(required(nodes, nodeId), nodes, period, visiting);
        }

        private SqlNode dimensionExpression(QueryPlan.Dimension dimension) {
            SqlNode field = column(dimension.fieldId());
            if (!dimension.dimensionId().equals(plan.timeWindow().dimensionId())) {
                return field;
            }
            return switch (plan.timeWindow().granularity()) {
                case DAY -> castDate(field);
                case WEEK -> function("DATE_FORMAT", field, stringLiteral("%x-W%v"));
                case MONTH -> function("DATE_FORMAT", field, stringLiteral("%Y-%m"));
                case QUARTER ->
                        function(
                                "CONCAT",
                                function("YEAR", field),
                                stringLiteral("-Q"),
                                function("QUARTER", field));
                case YEAR -> function("YEAR", field);
            };
        }

        private SqlNode filterPredicate(QueryPlan.Filter filter) {
            SqlNode field = column(filter.fieldId());
            List<SqlNode> values =
                    filter.values().stream()
                            .map(value -> parameter(filter.dataType(), value))
                            .toList();
            return switch (filter.operator()) {
                case EQ -> SqlStdOperatorTable.EQUALS.createCall(POS, field, values.getFirst());
                case NE -> SqlStdOperatorTable.NOT_EQUALS.createCall(POS, field, values.getFirst());
                case GT ->
                        SqlStdOperatorTable.GREATER_THAN.createCall(POS, field, values.getFirst());
                case GTE ->
                        SqlStdOperatorTable.GREATER_THAN_OR_EQUAL.createCall(
                                POS, field, values.getFirst());
                case LT -> SqlStdOperatorTable.LESS_THAN.createCall(POS, field, values.getFirst());
                case LTE ->
                        SqlStdOperatorTable.LESS_THAN_OR_EQUAL.createCall(
                                POS, field, values.getFirst());
                case IN ->
                        SqlStdOperatorTable.IN.createCall(POS, field, new SqlNodeList(values, POS));
                case BETWEEN ->
                        SqlStdOperatorTable.BETWEEN.createCall(
                                POS, field, values.get(0), values.get(1));
            };
        }

        private SqlNode periodPredicate(Period period) {
            QueryPlan.Field timeField = required(fields, plan.timeWindow().fieldId());
            SqlNode field = column(timeField.fieldId());
            return and(
                    SqlStdOperatorTable.GREATER_THAN_OR_EQUAL.createCall(
                            POS,
                            field,
                            parameter(
                                    timeField.dataType(),
                                    temporalValue(period.start(), timeField))),
                    SqlStdOperatorTable.LESS_THAN.createCall(
                            POS,
                            field,
                            parameter(
                                    timeField.dataType(), temporalValue(period.end(), timeField))));
        }

        private SqlNode parameter(SemanticCatalog.DataType type, String value) {
            int index = parameters.size();
            parameters.add(
                    new ExecuteApprovedQuery.QueryParameter(index, parameterType(type), value));
            return new SqlDynamicParam(index, POS);
        }

        private SqlNode column(String fieldId) {
            QueryPlan.Field field = required(fields, fieldId);
            QueryPlan.Dataset dataset = required(datasets, field.datasetId());
            referencedColumns.add(dataset.physicalObject().qualifiedColumn(field.physicalColumn()));
            return new SqlIdentifier(
                    List.of(aliases.get(field.datasetId()), field.physicalColumn()), POS);
        }

        private SqlNode function(String name, SqlNode... operands) {
            functions.add(name);
            SqlFunction function =
                    new SqlFunction(
                            name,
                            SqlKind.OTHER_FUNCTION,
                            null,
                            null,
                            null,
                            SqlFunctionCategory.SYSTEM);
            return function.createCall(POS, operands);
        }

        private SqlNode castDate(SqlNode operand) {
            functions.add("CAST");
            SqlDataTypeSpec dateType =
                    new SqlDataTypeSpec(new SqlBasicTypeNameSpec(SqlTypeName.DATE, POS), POS);
            return SqlStdOperatorTable.CAST.createCall(POS, operand, dateType);
        }

        private List<ExecuteApprovedQuery.QueryParameter> parameters() {
            return List.copyOf(parameters);
        }

        private List<String> referencedTables() {
            return plan.datasets().stream()
                    .map(QueryPlan.Dataset::physicalObject)
                    .map(PhysicalObjectName::qualifiedTable)
                    .sorted()
                    .toList();
        }

        private List<String> referencedColumns() {
            return List.copyOf(referencedColumns);
        }

        private List<String> allowedFunctions() {
            return List.copyOf(functions);
        }

        private String temporalValue(LocalDate date, QueryPlan.Field field) {
            if (field.dataType() == SemanticCatalog.DataType.DATE) {
                return date.toString();
            }
            return date.atStartOfDay(ZoneId.of(plan.timeWindow().timeZone()))
                    .toInstant()
                    .toString();
        }

        private static BigDecimal requiredConstant(BigDecimal value) {
            if (value == null) {
                throw new QueryCompilationException(
                        QueryCompilationException.Reason.FORMULA_INVALID);
            }
            return value;
        }

        private static SqlNode alias(SqlNode expression, String alias) {
            return SqlStdOperatorTable.AS.createCall(POS, expression, identifier(alias));
        }

        private static SqlIdentifier identifier(String value) {
            return new SqlIdentifier(value, POS);
        }

        private static SqlLiteral stringLiteral(String value) {
            return SqlLiteral.createCharString(value, POS);
        }

        private record Period(LocalDate start, LocalDate end) {}
    }

    private static ExecuteApprovedQuery.ParameterType parameterType(SemanticCatalog.DataType type) {
        return switch (type) {
            case STRING -> ExecuteApprovedQuery.ParameterType.STRING;
            case INTEGER -> ExecuteApprovedQuery.ParameterType.INTEGER;
            case DECIMAL -> ExecuteApprovedQuery.ParameterType.DECIMAL;
            case DATE -> ExecuteApprovedQuery.ParameterType.DATE;
            case TIMESTAMP -> ExecuteApprovedQuery.ParameterType.TIMESTAMP;
            case BOOLEAN -> ExecuteApprovedQuery.ParameterType.BOOLEAN;
        };
    }

    private static SqlNode and(SqlNode left, SqlNode right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return SqlStdOperatorTable.AND.createCall(POS, left, right);
    }

    private static <T> Map<String, T> index(
            List<T> values, java.util.function.Function<T, String> keyFunction) {
        LinkedHashMap<String, T> result = new LinkedHashMap<>();
        for (T value : values) {
            if (result.putIfAbsent(keyFunction.apply(value), value) != null) {
                throw new QueryCompilationException(
                        QueryCompilationException.Reason.ALLOWLIST_OBJECT_UNAVAILABLE);
            }
        }
        return Map.copyOf(result);
    }
}
