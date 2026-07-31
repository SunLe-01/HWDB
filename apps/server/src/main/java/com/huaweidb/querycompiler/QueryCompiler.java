package com.huaweidb.querycompiler;

import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;

public interface QueryCompiler {

    QueryCompilation compile(
            QueryValidationResult validation, AuthorizedSemanticCatalog authorizedCatalog);
}
