package com.huaweidb.queryir;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface QueryIrValidator {

    QueryValidationResult validate(
            QueryIr candidate, SubjectContext subject, RequestContext requestContext);
}
