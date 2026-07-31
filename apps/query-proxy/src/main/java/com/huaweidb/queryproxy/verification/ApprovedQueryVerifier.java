package com.huaweidb.queryproxy.verification;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.config.QueryProxyProperties;
import com.huaweidb.queryproxy.execution.QueryEngineRegistry;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.calcite.config.Lex;
import org.apache.calcite.sql.JoinConditionType;
import org.apache.calcite.sql.JoinType;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDynamicParam;
import org.apache.calcite.sql.SqlFunction;
import org.apache.calcite.sql.SqlHint;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlNumericLiteral;
import org.apache.calcite.sql.SqlOrderBy;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.dialect.MysqlSqlDialect;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.util.SqlBasicVisitor;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class ApprovedQueryVerifier {

    private static final SqlParserPos POS = SqlParserPos.ZERO;
    private static final SqlParser.Config PARSER_CONFIG =
            SqlParser.config()
                    .withLex(Lex.MYSQL)
                    .withConformance(SqlConformanceEnum.MYSQL_5)
                    .withIdentifierMaxLength(256);
    private static final Set<String> DANGEROUS_FUNCTIONS =
            Set.of(
                    "BENCHMARK",
                    "GET_LOCK",
                    "LOAD_FILE",
                    "MASTER_POS_WAIT",
                    "RELEASE_LOCK",
                    "SLEEP",
                    "SYS_EXEC",
                    "SYS_EVAL",
                    "UUID_SHORT");

    private final QueryProxyProperties properties;
    private final Clock clock;

    @Autowired
    public ApprovedQueryVerifier(QueryProxyProperties properties) {
        this(properties, Clock.systemUTC());
    }

    ApprovedQueryVerifier(QueryProxyProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public VerifiedQuery verify(ExecuteApprovedQuery request, Instant authenticatedAt) {
        requireContext(request, authenticatedAt);
        QueryProxyProperties.EngineSettings engine = requireEngine(request);
        SqlSelect select = parseSelect(request.sql());
        requireHint(select, request.requestId());
        Analysis analysis = analyze(select);
        requireEqual(analysis.tables, request.referencedTables());
        requireEqual(analysis.columns, request.referencedColumns());
        if (!analysis.functions.equals(normalize(request.allowedFunctions()))) {
            throw rejected();
        }
        if (!Set.copyOf(engine.allowedTables()).containsAll(analysis.tables)
                || !normalize(engine.allowedFunctions()).containsAll(analysis.functions)) {
            throw rejected();
        }
        if (request.maxRows() > engine.maximumRows()
                || request.estimatedCost() > engine.maximumCost()) {
            throw new QueryProxyException(ErrorCode.QUERY_COST_LIMIT_EXCEEDED);
        }
        requireParameters(analysis.parameters, request.parameters());
        requireLimit(select, request.maxRows());
        String canonicalSql =
                select.toSqlString(QueryEngineRegistry.dialect(engine.type())).getSql();
        String astHash = astHash(select);
        if (!astHash.equals(request.astHash())) {
            throw rejected();
        }
        return new VerifiedQuery(request, canonicalSql, astHash);
    }

    private QueryProxyProperties.EngineSettings requireEngine(ExecuteApprovedQuery request) {
        return properties.configuredEngines().stream()
                .filter(engine -> engine.engineId().equals(request.engineId()))
                .filter(engine -> engine.supportsDomain(request.domainId()))
                .findFirst()
                .orElseThrow(() -> new QueryProxyException(ErrorCode.QUERY_ENGINE_UNAVAILABLE));
    }

    private void requireContext(ExecuteApprovedQuery request, Instant authenticatedAt) {
        Instant now = Instant.now(clock);
        if (request == null
                || !properties.trustedServiceIdentity().equals(request.serviceIdentity())
                || !properties.acceptedPolicyVersions().contains(request.policyVersion())
                || !request.issuedAt().equals(authenticatedAt)
                || request.issuedAt().isAfter(now.plus(properties.signatureTolerance()))
                || request.expiresAt().isBefore(now)
                || Duration.between(request.issuedAt(), request.expiresAt())
                                .compareTo(properties.maximumRequestLifetime())
                        > 0
                || request.timeoutMs() > properties.queryTimeout().toMillis()
                || request.maxRows() > properties.maximumRows()
                || request.maxCost() > properties.maximumCost()
                || request.estimatedCost() > request.maxCost()) {
            throw rejected();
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
            throw rejected();
        } catch (SqlParseException exception) {
            throw new QueryProxyException(ErrorCode.SQL_POLICY_REJECTED, exception);
        }
    }

    private static void requireHint(SqlSelect select, String requestId) {
        SqlNodeList hints = select.getHints();
        if (hints == null || hints.size() != 1) {
            throw rejected();
        }
        SqlNode node = hints.getFirst();
        if (!(node instanceof SqlHint hint)
                || !"HDB_REQUEST_ID".equalsIgnoreCase(hint.getName())
                || hint.getOptionFormat() != SqlHint.HintOptionFormat.LITERAL_LIST
                || !hint.getOptionList().equals(List.of(requestId))) {
            throw rejected();
        }
    }

    private static Analysis analyze(SqlSelect select) {
        LinkedHashMap<String, String> aliases = new LinkedHashMap<>();
        TreeSet<String> tables = new TreeSet<>();
        relation(select.getFrom(), aliases, tables);
        Visitor visitor = new Visitor(select, aliases);
        select.accept(visitor);
        return new Analysis(tables, visitor.columns, visitor.functions, visitor.parameters);
    }

    private static void relation(
            SqlNode relation, Map<String, String> aliases, Set<String> tables) {
        if (relation instanceof SqlJoin join) {
            if (join.isNatural()
                    || join.getJoinType() != JoinType.INNER
                    || join.getConditionType() != JoinConditionType.ON
                    || join.getCondition() == null) {
                throw rejected();
            }
            relation(join.getLeft(), aliases, tables);
            relation(join.getRight(), aliases, tables);
            return;
        }
        if (relation instanceof SqlCall call
                && call.getKind() == SqlKind.AS
                && call.operandCount() == 2
                && call.operand(0) instanceof SqlIdentifier table
                && call.operand(1) instanceof SqlIdentifier alias) {
            addTable(table, alias, aliases, tables);
            return;
        }
        if (relation instanceof SqlIdentifier table) {
            addTable(table, new SqlIdentifier(table.getSimple(), POS), aliases, tables);
            return;
        }
        throw rejected();
    }

    private static void addTable(
            SqlIdentifier table,
            SqlIdentifier alias,
            Map<String, String> aliases,
            Set<String> tables) {
        if (table.isStar() || table.names.size() != 2 || !alias.isSimple()) {
            throw rejected();
        }
        String qualified = String.join(".", table.names);
        if (!tables.add(qualified) || aliases.putIfAbsent(alias.getSimple(), qualified) != null) {
            throw rejected();
        }
    }

    private static void requireParameters(
            List<Integer> indexes, List<ExecuteApprovedQuery.QueryParameter> parameters) {
        if (indexes.size() != parameters.size()) {
            throw rejected();
        }
        for (int index = 0; index < parameters.size(); index++) {
            ExecuteApprovedQuery.QueryParameter parameter = parameters.get(index);
            if (indexes.get(index) != index || parameter.index() != index) {
                throw rejected();
            }
            validateParameter(parameter);
        }
    }

    private static void validateParameter(ExecuteApprovedQuery.QueryParameter parameter) {
        if (parameter == null || parameter.dataType() == null || parameter.value() == null) {
            throw rejected();
        }
        try {
            String value = parameter.value();
            switch (parameter.dataType()) {
                case STRING -> {
                    if (value.length() > 4096) {
                        throw rejected();
                    }
                }
                case INTEGER -> new BigInteger(value);
                case DECIMAL -> new BigDecimal(value);
                case BOOLEAN -> {
                    if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                        throw rejected();
                    }
                }
                case DATE -> LocalDate.parse(value);
                case TIMESTAMP -> parseTimestamp(value);
                default -> throw rejected();
            }
        } catch (NumberFormatException | DateTimeParseException exception) {
            throw new QueryProxyException(ErrorCode.SQL_POLICY_REJECTED, exception);
        }
    }

    private static void parseTimestamp(String value) {
        try {
            Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            OffsetDateTime.parse(value);
        }
    }

    private static void requireLimit(SqlSelect select, long maxRows) {
        if (select.getOffset() != null
                || !(select.getFetch() instanceof SqlNumericLiteral literal)
                || !literal.isInteger()
                || literal.longValue(true) < 1
                || literal.longValue(true) > maxRows) {
            throw rejected();
        }
    }

    private static String astHash(SqlSelect select) {
        SqlSelect copy = (SqlSelect) select.clone(POS);
        copy.setHints(SqlNodeList.EMPTY);
        return sha256(copy.toSqlString(MysqlSqlDialect.DEFAULT).getSql());
    }

    private static void requireEqual(Set<String> actual, List<String> expected) {
        if (!actual.equals(Set.copyOf(expected))) {
            throw rejected();
        }
    }

    private static Set<String> normalize(List<String> values) {
        return values.stream()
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

    private static QueryProxyException rejected() {
        return new QueryProxyException(ErrorCode.SQL_POLICY_REJECTED);
    }

    private record Analysis(
            Set<String> tables,
            Set<String> columns,
            Set<String> functions,
            List<Integer> parameters) {}

    private static final class Visitor extends SqlBasicVisitor<Void> {

        private final SqlSelect root;
        private final Map<String, String> aliases;
        private final Set<String> columns = new TreeSet<>();
        private final Set<String> functions = new TreeSet<>();
        private final List<Integer> parameters = new ArrayList<>();
        private boolean rootVisited;

        private Visitor(SqlSelect root, Map<String, String> aliases) {
            this.root = root;
            this.aliases = aliases;
        }

        @Override
        public Void visit(SqlCall call) {
            if (call instanceof SqlSelect select) {
                if (rootVisited || select != root) {
                    throw rejected();
                }
                rootVisited = true;
            }
            if (call.getOperator() instanceof SqlFunction) {
                String name = call.getOperator().getName().toUpperCase(Locale.ROOT);
                if (DANGEROUS_FUNCTIONS.contains(name)) {
                    throw rejected();
                }
                functions.add(name);
            }
            return super.visit(call);
        }

        @Override
        public Void visit(SqlIdentifier identifier) {
            if (identifier.isStar()) {
                throw rejected();
            }
            if (identifier.names.size() == 2) {
                String table = aliases.get(identifier.names.getFirst());
                if (table != null) {
                    columns.add(table + "." + identifier.names.get(1));
                }
            } else if (identifier.names.size() > 2) {
                throw rejected();
            }
            return null;
        }

        @Override
        public Void visit(SqlDynamicParam parameter) {
            parameters.add(parameter.getIndex());
            return null;
        }
    }
}
