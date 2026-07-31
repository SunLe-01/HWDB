package com.huaweidb.queryexecution;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.sqlpolicy.ApprovedSql;

public interface QueryExecutionGateway {

    ApprovedQueryResult execute(
            CompiledQuery compiledQuery,
            ApprovedSql approvedSql,
            SubjectContext subject,
            RequestContext requestContext);

    void cancel(String queryId, String targetRequestId, RequestContext requestContext);
}
