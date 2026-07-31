package com.huaweidb.querycompiler;

import java.util.Objects;

public record QueryCompilation(QueryPlan plan, CompiledQuery compiledQuery) {

    public QueryCompilation {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(compiledQuery, "compiledQuery");
    }
}
