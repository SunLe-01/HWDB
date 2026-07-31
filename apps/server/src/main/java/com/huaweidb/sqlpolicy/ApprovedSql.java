package com.huaweidb.sqlpolicy;

import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import java.util.List;
import java.util.Objects;

public record ApprovedSql(
        String sql,
        String astHash,
        List<ExecuteApprovedQuery.QueryParameter> parameters,
        List<String> referencedTables,
        List<String> referencedColumns,
        List<String> allowedFunctions,
        List<String> maskedOutputIds,
        List<String> appliedRules,
        long maxRows,
        long maxCost) {

    public ApprovedSql {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(astHash, "astHash");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        referencedTables =
                List.copyOf(Objects.requireNonNull(referencedTables, "referencedTables"));
        referencedColumns =
                List.copyOf(Objects.requireNonNull(referencedColumns, "referencedColumns"));
        allowedFunctions =
                List.copyOf(Objects.requireNonNull(allowedFunctions, "allowedFunctions"));
        maskedOutputIds = List.copyOf(Objects.requireNonNull(maskedOutputIds, "maskedOutputIds"));
        appliedRules = List.copyOf(Objects.requireNonNull(appliedRules, "appliedRules"));
    }
}
