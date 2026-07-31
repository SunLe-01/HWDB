package com.huaweidb.api.policy;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.PolicyEvaluationRequest;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import com.huaweidb.requestcontext.RequestContextAccessor;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/policies")
public class PolicyController {

    private final PolicyDecisionPoint policyDecisionPoint;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    public PolicyController(
            PolicyDecisionPoint policyDecisionPoint,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.policyDecisionPoint = policyDecisionPoint;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @PostMapping("/evaluate")
    public ResponseEntity<PolicyDecision> evaluate(
            @Valid @RequestBody PolicyEvaluationRequest request) {
        SubjectContext subject = subjectContextAccessor.requireCurrent();
        RequestContext requestContext = requestContextAccessor.requireCurrent();
        PolicyTarget target =
                new PolicyTarget(
                        PolicyAction.valueOf(request.action().name()),
                        new ResourceName(request.resource()));
        PolicyDecision decision = policyDecisionPoint.evaluate(subject, target, requestContext);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(decision);
    }
}
