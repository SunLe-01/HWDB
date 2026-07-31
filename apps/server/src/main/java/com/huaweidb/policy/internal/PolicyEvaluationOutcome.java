package com.huaweidb.policy.internal;

import com.huaweidb.contracts.v1.PolicyDecision;
import java.util.List;
import java.util.Objects;

record PolicyEvaluationOutcome(
        PolicyDecision.Effect effect,
        List<String> reasonCodes,
        PolicyDecision.DataConstraints dataConstraints) {

    PolicyEvaluationOutcome {
        Objects.requireNonNull(effect, "effect");
        reasonCodes = List.copyOf(Objects.requireNonNull(reasonCodes, "reasonCodes"));
        Objects.requireNonNull(dataConstraints, "dataConstraints");
    }

    static PolicyEvaluationOutcome deny(String reasonCode) {
        return new PolicyEvaluationOutcome(
                PolicyDecision.Effect.DENY,
                List.of(reasonCode),
                new PolicyDecision.DataConstraints(
                        List.of(), List.of(), List.of(), List.of(), 1L, 1L, false, false));
    }
}
