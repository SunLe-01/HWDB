package com.huaweidb.queryexecution;

import com.huaweidb.contracts.v1.SubjectContext;

/** Selects a configured analytical engine without accepting a client supplied data source. */
public interface QueryEngineRouter {

    String route(String domainId, SubjectContext subject);
}
