package com.huaweidb.sqlpolicy.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.PhysicalObjectName;
import com.huaweidb.querycompiler.QueryPlan;
import com.huaweidb.sqlpolicy.ApprovedSql;
import com.huaweidb.sqlpolicy.SqlPolicyEnforcer;
import com.huaweidb.sqlpolicy.SqlPolicyException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDynamicParam;
import org.apache.calcite.sql.SqlFunction;
import org.apache.calcite.sql.SqlFunctionCategory;
import org.apache.calcite.sql.SqlHint;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlLiteral;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlNumericLiteral;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.fun.SqlStdOperatorTable;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.springframework.stereotype.Service;

@Service
class DeterministicSqlPolicyEnforcer implements SqlPolicyEnforcer {

    private static final SqlParserPos POS = SqlParserPos.ZERO;
    private static final Pattern SAFE_REQUEST_ID =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final SqlParser.Config PARSER_CONFIG =
            SqlParser.config()
                    .withLex(Lex.MYSQL)
                    .withConformance(SqlConformanceEnum.MYSQL_5)
                    .withIdentifierMaxLength(256);

    private final AuditRecorder auditRecorder;
    private final SqlAstAnalyzer analyzer = new SqlAstAnalyzer();

    DeterministicSqlPolicyEnforcer(AuditRecorder auditRecorder) {
        this.auditRecorder = auditRecorder;
    }

    @Override
    public ApprovedSql approve(
            QueryPlan plan, CompiledQuery compiledQuery, String requestId, String subjectId) {
        try {
            ApprovedSql approved = doApprove(plan, compiledQuery, requestId);
            audit(
                    plan,
                    subjectId,
                    AuditEvent.Outcome.SUCCESS,
                    List.of(
                            new AuditEvent.AuditAttribute(
                                    "compiler_ast_hash", compiledQuery.compilerAstHash()),
                            new AuditEvent.AuditAttribute("approved_ast_hash", approved.astHash()),
                            new AuditEvent.AuditAttribute(
                                    "rule_hits", String.join(",", approved.appliedRules()))));
            return approved;
        } catch (SqlPolicyException exception) {
            audit(
                    plan,
                    subjectId,
                    AuditEvent.Outcome.DENIED,
                    List.of(
                            new AuditEvent.AuditAttribute(
                                    "compiler_ast_hash", safeHash(compiledQuery)),
                            new AuditEvent.AuditAttribute(
                                    "reason_code", exception.reason().name())));
            throw exception;
        } catch (RuntimeException exception) {
            audit(
                    plan,
                    subjectId,
                    AuditEvent.Outcome.FAILED,
                    List.of(
                            new AuditEvent.AuditAttribute(
                                    "compiler_ast_hash", safeHash(compiledQuery)),
                            new AuditEvent.AuditAttribute(
                                    "reason_code",
                                    SqlPolicyException.Reason.POLICY_REWRITE_FAILED.name())));
            throw new SqlPolicyException(
                    SqlPolicyException.Reason.POLICY_REWRITE_FAILED, exception);
        }
    }

    private ApprovedSql doApprove(QueryPlan plan, CompiledQuery compiledQuery, String requestId) {
        requireContext(plan, compiledQuery, requestId);
        SqlSelect select = parseSelect(compiledQuery.sql());
        String compilerHash = astHash(select);
        if (!compilerHash.equals(compiledQuery.compilerAstHash())) {
            throw rejected(SqlPolicyException.Reason.CONTEXT_MISMATCH);
        }

        SqlAstAnalysis before = analyzer.analyze(select);
        requireAnalysis(
                before,
                compiledQuery.referencedTables(),
                compiledQuery.referencedColumns(),
                compiledQuery.allowedFunctions());
        requireParameters(before.dynamicParameterIndexes(), compiledQuery.parameters());

        RewriteContext rewrite = new RewriteContext(plan, before, compiledQuery.parameters());
        List<String> maskedOutputs = rewrite.applyMasks(select);
        SqlNode policyPredicate = rewrite.policyPredicate();
        select.setWhere(and(select.getWhere(), policyPredicate));
        forceLimit(select, Math.min(plan.requestedLimit(), plan.maxRows()));
        select.setHints(
                new SqlNodeList(
                        List.of(
                                new SqlHint(
                                        POS,
                                        new SqlIdentifier("HDB_REQUEST_ID", POS),
                                        new SqlNodeList(
                                                List.of(
                                                        SqlLiteral.createCharString(
                                                                requestId, POS)),
                                                POS),
                                        SqlHint.HintOptionFormat.LITERAL_LIST)),
                        POS));

        String rewrittenSql = select.toSqlString(MysqlSqlDialect.DEFAULT).getSql();
        SqlSelect reparsed = parseSelect(rewrittenSql);
        SqlAstAnalysis after = analyzer.analyze(reparsed);
        requireParameters(after.dynamicParameterIndexes(), rewrite.parameters());
        requireFinalObjects(plan, after);

        List<String> rules = new ArrayList<>();
        if (!plan.rowFilters().isEmpty()) {
            rules.add("ROW_FILTER");
        }
        rules.add("TIME_RANGE");
        if (!maskedOutputs.isEmpty()) {
            rules.add("COLUMN_MASK");
        }
        rules.add("MAX_ROWS");
        rules.add("REQUEST_TAG");
        rules.sort(String::compareTo);
        return new ApprovedSql(
                rewrittenSql,
                astHash(reparsed),
                rewrite.parameters(),
                after.tables().stream().sorted().toList(),
                after.columns().stream().sorted().toList(),
                after.functions().stream().sorted().toList(),
                maskedOutputs,
                rules,
                Math.min(plan.requestedLimit(), plan.maxRows()),
                plan.maxCost());
    }

    private static void requireContext(QueryPlan plan, CompiledQuery query, String requestId) {
        if (plan == null
                || query == null
                || requestId == null
                || !SAFE_REQUEST_ID.matcher(requestId).matches()
                || !plan.queryId().equals(query.queryId())
                || !plan.domainId().equals(query.domainId())
                || !plan.semanticModelVersion().equals(query.semanticModelVersion())
                || !plan.semanticVersion().equals(query.semanticVersion())
                || !plan.policyVersion().equals(query.policyVersion())
                || !plan.irHash().equals(query.irHash())
                || query.expectedCost() > plan.maxCost()
                || query.maxRows() > plan.maxRows()) {
            throw rejected(SqlPolicyException.Reason.CONTEXT_MISMATCH);
        }
    }

    private static void requireAnalysis(
            SqlAstAnalysis analysis,
            List<String> tables,
            List<String> columns,
            List<String> functions) {
        if (!analysis.tables().equals(Set.copyOf(tables))
                || !analysis.columns().equals(Set.copyOf(columns))) {
            throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
        }
        if (!analysis.functions().equals(normalized(functions))) {
            throw rejected(SqlPolicyException.Reason.FUNCTION_NOT_ALLOWED);
        }
    }

    private static void requireFinalObjects(QueryPlan plan, SqlAstAnalysis analysis) {
        Set<String> tables =
                plan.datasets().stream()
                        .map(QueryPlan.Dataset::physicalObject)
                        .map(PhysicalObjectName::qualifiedTable)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Set<String> columns =
                plan.fields().stream()
                        .map(
                                field -> {
                                    QueryPlan.Dataset dataset =
                                            requireDataset(plan, field.datasetId());
                                    return dataset.physicalObject()
                                            .qualifiedColumn(field.physicalColumn());
                                })
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!analysis.tables().equals(tables) || !columns.containsAll(analysis.columns())) {
            throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
        }
    }

    private static QueryPlan.Dataset requireDataset(QueryPlan plan, String datasetId) {
        return plan.datasets().stream()
                .filter(dataset -> dataset.datasetId().equals(datasetId))
                .findFirst()
                .orElseThrow(() -> rejected(SqlPolicyException.Reason.OBJECT_MISMATCH));
    }

    private static void requireParameters(
            List<Integer> astIndexes, List<ExecuteApprovedQuery.QueryParameter> parameters) {
        if (astIndexes.size() != parameters.size()) {
            throw rejected(SqlPolicyException.Reason.PARAMETER_MISMATCH);
        }
        for (int index = 0; index < parameters.size(); index++) {
            if (parameters.get(index).index() != index || astIndexes.get(index) != index) {
                throw rejected(SqlPolicyException.Reason.PARAMETER_MISMATCH);
            }
        }
    }

    private static SqlSelect parseSelect(String sql) {
        try {
            SqlNode parsed = SqlParser.create(sql, PARSER_CONFIG).parseStmt();
            if (parsed instanceof SqlSelect select) {
                return select;
            }
            if (parsed instanceof SqlOrderBy orderBy && orderBy.query instanceof SqlSelect select) {
                select.setOrderBy(orderBy.orderList);
                select.setOffset(orderBy.offset);
                select.setFetch(orderBy.fetch);
                return select;
            }
            throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
        } catch (SqlParseException exception) {
            throw new SqlPolicyException(SqlPolicyException.Reason.PARSE_FAILED, exception);
        }
    }

    private static void forceLimit(SqlSelect select, long policyLimit) {
        long current = policyLimit;
        if (select.getFetch() != null) {
            if (!(select.getFetch() instanceof SqlNumericLiteral numeric) || !numeric.isInteger()) {
                throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
            }
            current = Math.min(current, numeric.longValue(true));
        }
        if (current < 1) {
            throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
        }
        select.setFetch(SqlLiteral.createExactNumeric(Long.toString(current), POS));
    }

    private static String astHash(SqlSelect select) {
        SqlSelect copy = (SqlSelect) select.clone(POS);
        copy.setHints(SqlNodeList.EMPTY);
        return sha256(copy.toSqlString(MysqlSqlDialect.DEFAULT).getSql());
    }

    private static Set<String> normalized(List<String> functions) {
        return functions.stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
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

    private void audit(
            QueryPlan plan,
            String subjectId,
            AuditEvent.Outcome outcome,
            List<AuditEvent.AuditAttribute> attributes) {
        String resourceId = plan == null ? "unavailable" : plan.queryId();
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.SQL_POLICY,
                        subjectId,
                        outcome,
                        "sql_policy",
                        resourceId,
                        attributes));
    }

    private static String safeHash(CompiledQuery compiledQuery) {
        if (compiledQuery == null || compiledQuery.compilerAstHash() == null) {
            return "unavailable";
        }
        return compiledQuery.compilerAstHash();
    }

    private static SqlPolicyException rejected(SqlPolicyException.Reason reason) {
        return new SqlPolicyException(reason);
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

    private static final class RewriteContext {

        private final QueryPlan plan;
        private final Map<String, QueryPlan.Dataset> datasets;
        private final Map<String, QueryPlan.Field> fields;
        private final Map<String, String> datasetAliases;
        private final List<ExecuteApprovedQuery.QueryParameter> parameters;

        private RewriteContext(
                QueryPlan plan,
                SqlAstAnalysis analysis,
                List<ExecuteApprovedQuery.QueryParameter> existingParameters) {
            this.plan = plan;
            datasets = index(plan.datasets(), QueryPlan.Dataset::datasetId);
            fields = index(plan.fields(), QueryPlan.Field::fieldId);
            parameters = new ArrayList<>(existingParameters);
            Map<String, String> aliases = new HashMap<>();
            Map<String, String> datasetByTable = new HashMap<>();
            plan.datasets()
                    .forEach(
                            dataset ->
                                    datasetByTable.put(
                                            dataset.physicalObject().qualifiedTable(),
                                            dataset.datasetId()));
            analysis.aliases()
                    .forEach(
                            (alias, table) -> {
                                String datasetId = datasetByTable.get(table);
                                if (datasetId == null
                                        || aliases.putIfAbsent(datasetId, alias) != null) {
                                    throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
                                }
                            });
            datasetAliases = Map.copyOf(aliases);
        }

        private List<String> applyMasks(SqlSelect select) {
            Map<String, PolicyDecision.MaskType> masks = new LinkedHashMap<>();
            for (PolicyDecision.ColumnMask mask : plan.columnMasks()) {
                if (masks.putIfAbsent(mask.fieldId(), mask.maskType()) != null) {
                    throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
                }
            }
            SqlNodeList selectList = select.getSelectList();
            SqlNodeList group = select.getGroup();
            if (selectList == null || group == null) {
                throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
            }
            Map<String, String> outputFieldIds = new HashMap<>();
            plan.dimensions().stream()
                    .filter(QueryPlan.Dimension::selected)
                    .forEach(
                            dimension ->
                                    outputFieldIds.put(
                                            dimension.dimensionId(), dimension.fieldId()));

            TreeSet<String> masked = new TreeSet<>();
            for (SqlNode item : selectList) {
                if (!(item instanceof SqlCall call)
                        || call.getKind() != org.apache.calcite.sql.SqlKind.AS
                        || call.operandCount() != 2
                        || !(call.operand(1) instanceof SqlIdentifier alias)) {
                    throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
                }
                String fieldId = outputFieldIds.get(alias.getSimple());
                PolicyDecision.MaskType mask = masks.get(fieldId);
                if (mask == null) {
                    continue;
                }
                SqlNode expression = call.operand(0);
                SqlNode replacement = maskedExpression(expression, mask);
                call.setOperand(0, replacement);
                boolean groupUpdated = false;
                for (int index = 0; index < group.size(); index++) {
                    if (group.get(index).equalsDeep(expression, true)) {
                        group.set(index, SqlNode.clone(replacement));
                        groupUpdated = true;
                    }
                }
                if (!groupUpdated) {
                    throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
                }
                masked.add(alias.getSimple());
            }
            return List.copyOf(masked);
        }

        private SqlNode policyPredicate() {
            SqlNode result = null;
            for (PolicyDecision.RowFilter filter :
                    plan.rowFilters().stream()
                            .sorted(Comparator.comparing(PolicyDecision.RowFilter::fieldId))
                            .toList()) {
                QueryPlan.Field field = fields.get(filter.fieldId());
                if (field == null) {
                    throw rejected(SqlPolicyException.Reason.POLICY_FIELD_UNAVAILABLE);
                }
                List<SqlNode> values =
                        filter.values().stream()
                                .map(value -> parameter(field.dataType(), value))
                                .toList();
                SqlNode predicate =
                        switch (filter.operator()) {
                            case EQ ->
                                    SqlStdOperatorTable.EQUALS.createCall(
                                            POS, column(field), values.getFirst());
                            case IN ->
                                    SqlStdOperatorTable.IN.createCall(
                                            POS, column(field), new SqlNodeList(values, POS));
                        };
                result = and(result, predicate);
            }

            QueryPlan.Field timeField = fields.get(plan.timeWindow().fieldId());
            if (timeField == null) {
                throw rejected(SqlPolicyException.Reason.POLICY_FIELD_UNAVAILABLE);
            }
            LocalDate start = plan.timeWindow().startInclusive();
            LocalDate end = plan.timeWindow().endExclusive();
            if (plan.comparisonWindow() != null) {
                start = min(start, plan.comparisonWindow().startInclusive());
                end = max(end, plan.comparisonWindow().endExclusive());
            }
            SqlNode timePredicate =
                    and(
                            SqlStdOperatorTable.GREATER_THAN_OR_EQUAL.createCall(
                                    POS,
                                    column(timeField),
                                    parameter(
                                            timeField.dataType(), temporalValue(start, timeField))),
                            SqlStdOperatorTable.LESS_THAN.createCall(
                                    POS,
                                    column(timeField),
                                    parameter(
                                            timeField.dataType(), temporalValue(end, timeField))));
            return and(result, timePredicate);
        }

        private SqlNode column(QueryPlan.Field field) {
            String alias = datasetAliases.get(field.datasetId());
            if (alias == null) {
                throw rejected(SqlPolicyException.Reason.POLICY_FIELD_UNAVAILABLE);
            }
            return new SqlIdentifier(List.of(alias, field.physicalColumn()), POS);
        }

        private SqlNode parameter(SemanticCatalog.DataType type, String value) {
            validateValue(type, value);
            int index = parameters.size();
            parameters.add(
                    new ExecuteApprovedQuery.QueryParameter(index, parameterType(type), value));
            return new SqlDynamicParam(index, POS);
        }

        private String temporalValue(LocalDate date, QueryPlan.Field field) {
            if (field.dataType() == SemanticCatalog.DataType.DATE) {
                return date.toString();
            }
            return date.atStartOfDay(ZoneId.of(plan.timeWindow().timeZone()))
                    .toInstant()
                    .toString();
        }

        private List<ExecuteApprovedQuery.QueryParameter> parameters() {
            return List.copyOf(parameters);
        }

        private static SqlNode maskedExpression(
                SqlNode expression, PolicyDecision.MaskType maskType) {
            return switch (maskType) {
                case LAST4 ->
                        function("RIGHT", expression, SqlLiteral.createExactNumeric("4", POS));
                case HASH ->
                        function("SHA2", expression, SqlLiteral.createExactNumeric("256", POS));
                case REDACT -> SqlLiteral.createCharString("[REDACTED]", POS);
            };
        }

        private static SqlNode function(String name, SqlNode... operands) {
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

        private static <T> Map<String, T> index(
                List<T> values, java.util.function.Function<T, String> key) {
            LinkedHashMap<String, T> result = new LinkedHashMap<>();
            for (T value : values) {
                if (result.putIfAbsent(key.apply(value), value) != null) {
                    throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
                }
            }
            return Map.copyOf(result);
        }

        private static LocalDate min(LocalDate left, LocalDate right) {
            return left.isBefore(right) ? left : right;
        }

        private static LocalDate max(LocalDate left, LocalDate right) {
            return left.isAfter(right) ? left : right;
        }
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

    private static void validateValue(SemanticCatalog.DataType type, String value) {
        if (value == null) {
            throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
        }
        try {
            switch (type) {
                case STRING -> {
                    if (value.isBlank()) {
                        throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
                    }
                }
                case INTEGER -> new BigInteger(value);
                case DECIMAL -> new BigDecimal(value);
                case DATE -> LocalDate.parse(value);
                case TIMESTAMP -> parseTimestamp(value);
                case BOOLEAN -> {
                    if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                        throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
                    }
                }
                default -> throw rejected(SqlPolicyException.Reason.POLICY_REWRITE_FAILED);
            }
        } catch (NumberFormatException | DateTimeParseException exception) {
            throw new SqlPolicyException(
                    SqlPolicyException.Reason.POLICY_REWRITE_FAILED, exception);
        }
    }

    private static void parseTimestamp(String value) {
        try {
            Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            OffsetDateTime.parse(value);
        }
    }
}
