package com.huaweidb.sqlpolicy.internal;

import com.huaweidb.sqlpolicy.SqlPolicyException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.calcite.sql.JoinConditionType;
import org.apache.calcite.sql.JoinType;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDynamicParam;
import org.apache.calcite.sql.SqlFunction;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.util.SqlBasicVisitor;

final class SqlAstAnalyzer {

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

    SqlAstAnalysis analyze(SqlNode statement) {
        if (!(statement instanceof SqlSelect select)) {
            throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
        }
        LinkedHashMap<String, String> aliases = new LinkedHashMap<>();
        TreeSet<String> tables = new TreeSet<>();
        relation(select.getFrom(), aliases, tables);
        AnalysisVisitor visitor = new AnalysisVisitor(select, aliases);
        select.accept(visitor);
        return new SqlAstAnalysis(
                Set.copyOf(tables),
                Set.copyOf(visitor.columns),
                Set.copyOf(visitor.functions),
                List.copyOf(visitor.parameters),
                Map.copyOf(aliases));
    }

    private static void relation(
            SqlNode relation, Map<String, String> aliases, Set<String> tables) {
        if (relation instanceof SqlJoin join) {
            if (join.isNatural()
                    || join.getJoinType() != JoinType.INNER
                    || join.getConditionType() != JoinConditionType.ON
                    || join.getCondition() == null) {
                throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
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
            addTable(
                    table,
                    new SqlIdentifier(table.getSimple(), table.getParserPosition()),
                    aliases,
                    tables);
            return;
        }
        throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
    }

    private static void addTable(
            SqlIdentifier table,
            SqlIdentifier alias,
            Map<String, String> aliases,
            Set<String> tables) {
        if (table.isStar() || table.names.size() != 2 || !alias.isSimple()) {
            throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
        }
        String qualified = String.join(".", table.names);
        if (!tables.add(qualified) || aliases.putIfAbsent(alias.getSimple(), qualified) != null) {
            throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
        }
    }

    private static SqlPolicyException rejected(SqlPolicyException.Reason reason) {
        return new SqlPolicyException(reason);
    }

    private static final class AnalysisVisitor extends SqlBasicVisitor<Void> {

        private final SqlSelect root;
        private final Map<String, String> aliases;
        private final Set<String> columns = new TreeSet<>();
        private final Set<String> functions = new TreeSet<>();
        private final List<Integer> parameters = new ArrayList<>();
        private boolean rootVisited;

        private AnalysisVisitor(SqlSelect root, Map<String, String> aliases) {
            this.root = root;
            this.aliases = aliases;
        }

        @Override
        public Void visit(SqlCall call) {
            if (call instanceof SqlSelect select) {
                if (rootVisited || select != root) {
                    throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
                }
                rootVisited = true;
            }
            if (call.getOperator() instanceof SqlFunction) {
                String name = call.getOperator().getName().toUpperCase(Locale.ROOT);
                if (DANGEROUS_FUNCTIONS.contains(name)) {
                    throw rejected(SqlPolicyException.Reason.FUNCTION_NOT_ALLOWED);
                }
                functions.add(name);
            }
            return super.visit(call);
        }

        @Override
        public Void visit(SqlIdentifier identifier) {
            if (identifier.isStar()) {
                throw rejected(SqlPolicyException.Reason.STATEMENT_NOT_ALLOWED);
            }
            if (identifier.names.size() == 2) {
                String table = aliases.get(identifier.names.getFirst());
                if (table != null) {
                    columns.add(table + "." + identifier.names.get(1));
                }
            } else if (identifier.names.size() > 2) {
                throw rejected(SqlPolicyException.Reason.OBJECT_MISMATCH);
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
