package com.huaweidb.querycompiler;

import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import java.util.List;
import java.util.Objects;

public record CompiledQuery(
        String queryId,
        String domainId,
        String semanticModelVersion,
        String semanticVersion,
        String policyVersion,
        String irHash,
        String compilerAstHash,
        String sql,
        List<ExecuteApprovedQuery.QueryParameter> parameters,
        List<String> referencedTables,
        List<String> referencedColumns,
        List<String> allowedFunctions,
        long expectedCost,
        long maxRows) {

    public CompiledQuery {
        Objects.requireNonNull(queryId, "queryId");
        Objects.requireNonNull(domainId, "domainId");
        Objects.requireNonNull(semanticModelVersion, "semanticModelVersion");
        Objects.requireNonNull(semanticVersion, "semanticVersion");
        Objects.requireNonNull(policyVersion, "policyVersion");
        Objects.requireNonNull(irHash, "irHash");
        Objects.requireNonNull(compilerAstHash, "compilerAstHash");
        Objects.requireNonNull(sql, "sql");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        referencedTables =
                List.copyOf(Objects.requireNonNull(referencedTables, "referencedTables"));
        referencedColumns =
                List.copyOf(Objects.requireNonNull(referencedColumns, "referencedColumns"));
        allowedFunctions =
                List.copyOf(Objects.requireNonNull(allowedFunctions, "allowedFunctions"));
    }
}
