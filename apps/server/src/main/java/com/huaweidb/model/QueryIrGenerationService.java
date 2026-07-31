package com.huaweidb.model;

import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface QueryIrGenerationService {

    QueryIrGenerationResult generate(
            NaturalLanguageQueryRequest request,
            SubjectContext subject,
            RequestContext requestContext);
}
