package com.huaweidb.policy.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.IdentityProvider;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import com.huaweidb.requestcontext.RequestContextAccessor;
import io.opentelemetry.context.Scope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "debug=false")
@ActiveProfiles("test")
class LocalPolicyDecisionPointIntegrationTests {

    @Autowired private LocalPolicyDecisionPoint decisionPoint;
    @Autowired private IdentityProvider identityProvider;
    @Autowired private RequestContextAccessor requestContextAccessor;

    @BeforeEach
    void clearCache() {
        decisionPoint.invalidateAll();
    }

    @Test
    void defaultsToDenyForUnmatchedResource() {
        SubjectContext subject =
                identityProvider.resolveActiveIdentity("usr-east-analyst").subjectContext();
        PolicyDecision decision =
                evaluate(subject, PolicyAction.QUERY, "metric:unregistered_metric");

        assertThat(decision.effect()).isEqualTo(PolicyDecision.Effect.DENY);
        assertThat(decision.reasonCodes()).containsExactly("DENY_RBAC_DEFAULT");
        assertThat(decision.dataConstraints().visibleAssets()).isEmpty();
    }

    @Test
    void appliesDenyPriorityAndMergesConstraintsConservatively() {
        SubjectContext subject =
                new SubjectContext(
                        ContractVersions.V1,
                        "usr-conflicting-roles",
                        SubjectContext.SubjectType.USER,
                        "org-east-sales",
                        List.of("SALES_ANALYST", "REGION_MANAGER"),
                        List.of(
                                new SubjectContext.SubjectAttribute("region", "EAST"),
                                new SubjectContext.SubjectAttribute(
                                        "data_clearance", "CONFIDENTIAL")),
                        1L);

        PolicyDecision query = evaluate(subject, PolicyAction.QUERY, "domain:retail_sales");
        assertThat(query.effect()).isEqualTo(PolicyDecision.Effect.ALLOW);
        assertThat(query.dataConstraints().rowFilters()).hasSize(1);
        assertThat(query.dataConstraints().columnMasks())
                .containsExactly(
                        new PolicyDecision.ColumnMask(
                                "customer.phone", PolicyDecision.MaskType.REDACT));
        assertThat(query.dataConstraints().maxRows()).isEqualTo(1000);
        assertThat(query.dataConstraints().maxCost()).isEqualTo(100000);
        assertThat(query.dataConstraints().exportAllowed()).isFalse();

        PolicyDecision export = evaluate(subject, PolicyAction.EXPORT, "domain:retail_sales");
        assertThat(export.effect()).isEqualTo(PolicyDecision.Effect.DENY);
        assertThat(export.reasonCodes()).containsExactly("DENY_RBAC_EXPLICIT");
    }

    @Test
    void rejectsInsufficientAndUnknownClearance() {
        SubjectContext insufficient = managerWithClearance("INTERNAL", 1L);
        SubjectContext unknown = managerWithClearance("UNRECOGNIZED", 2L);

        assertThat(evaluate(insufficient, PolicyAction.QUERY, "domain:retail_sales").effect())
                .isEqualTo(PolicyDecision.Effect.DENY);
        assertThat(evaluate(unknown, PolicyAction.QUERY, "domain:retail_sales").effect())
                .isEqualTo(PolicyDecision.Effect.DENY);
    }

    @Test
    void cachesByAuthorizationVersionAndSupportsExplicitInvalidation() {
        SubjectContext versionOne = managerWithClearance("CONFIDENTIAL", 1L);
        SubjectContext versionTwo = managerWithClearance("CONFIDENTIAL", 2L);

        evaluate(versionOne, PolicyAction.QUERY, "domain:retail_sales");
        long hitsBefore = decisionPoint.cacheHitCount();
        evaluate(versionOne, PolicyAction.QUERY, "domain:retail_sales");
        assertThat(decisionPoint.cacheHitCount()).isGreaterThan(hitsBefore);
        assertThat(decisionPoint.cacheEntryCount()).isEqualTo(1);

        evaluate(versionTwo, PolicyAction.QUERY, "domain:retail_sales");
        assertThat(decisionPoint.cacheEntryCount()).isEqualTo(2);
        decisionPoint.invalidateSubject(versionOne.subjectId());
        assertThat(decisionPoint.cacheEntryCount()).isZero();
    }

    private PolicyDecision evaluate(SubjectContext subject, PolicyAction action, String resource) {
        RequestContext context =
                new RequestContext(
                        ContractVersions.V1,
                        UUID.randomUUID().toString(),
                        UUID.randomUUID().toString().replace("-", ""),
                        RequestContext.Caller.TEST,
                        "zh-CN",
                        Instant.now(),
                        null);
        try (Scope ignored = requestContextAccessor.bind(context)) {
            return decisionPoint.evaluate(
                    subject, new PolicyTarget(action, new ResourceName(resource)), context);
        }
    }

    private static SubjectContext managerWithClearance(String clearance, long version) {
        return new SubjectContext(
                ContractVersions.V1,
                "usr-manager-test",
                SubjectContext.SubjectType.USER,
                "org-south-sales",
                List.of("REGION_MANAGER"),
                List.of(
                        new SubjectContext.SubjectAttribute("region", "SOUTH"),
                        new SubjectContext.SubjectAttribute("data_clearance", clearance)),
                version);
    }
}
