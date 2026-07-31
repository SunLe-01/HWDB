package com.huaweidb.sqlpolicy;

import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.querycompiler.QueryPlan;

public interface SqlPolicyEnforcer {

    ApprovedSql approve(
            QueryPlan plan, CompiledQuery compiledQuery, String requestId, String subjectId);
}
