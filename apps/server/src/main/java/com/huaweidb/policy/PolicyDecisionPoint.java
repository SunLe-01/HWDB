package com.huaweidb.policy;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface PolicyDecisionPoint {

    PolicyDecision evaluate(
            SubjectContext subject, PolicyTarget target, RequestContext requestContext);

    void invalidateSubject(String subjectId);

    void invalidateAll();
}
