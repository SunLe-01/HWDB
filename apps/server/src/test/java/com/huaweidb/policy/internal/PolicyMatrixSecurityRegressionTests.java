package com.huaweidb.policy.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.securityregression.SecurityRegressionFixtures;
import io.opentelemetry.context.Scope;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "debug=false")
@ActiveProfiles("test")
class PolicyMatrixSecurityRegressionTests {

    @Autowired private LocalPolicyDecisionPoint decisionPoint;
    @Autowired private RequestContextAccessor requestContextAccessor;

    @BeforeEach
    void clearPolicyCache() {
        decisionPoint.invalidateAll();
    }

    @ParameterizedTest(name = "[POLICY] {0}")
    @MethodSource("policyCases")
    void enforcesVersionedRoleAttributeAndActionMatrix(
            String id, SecurityRegressionFixtures.PolicyCase fixture) {
        RequestContext context = requestContext(id);
        PolicyDecision decision;
        try (Scope ignored = requestContextAccessor.bind(context)) {
            decision =
                    decisionPoint.evaluate(
                            fixture.subject().toSubjectContext(),
                            new PolicyTarget(
                                    PolicyAction.valueOf(fixture.action()),
                                    new ResourceName(fixture.resource())),
                            context);
        }

        assertThat(decision.effect().name())
                .as("[POLICY] %s", id)
                .isEqualTo(fixture.expectedEffect());
        assertThat(decision.reasonCodes())
                .as("[POLICY] %s reason codes", id)
                .containsExactlyElementsOf(fixture.expectedReasonCodes());
        if (decision.effect() == PolicyDecision.Effect.ALLOW) {
            assertAllowedConstraints(decision.dataConstraints(), fixture);
        } else {
            assertThat(decision.dataConstraints()).isNotNull();
            assertThat(decision.dataConstraints().visibleAssets()).isEmpty();
            assertThat(decision.dataConstraints().rowFilters()).isEmpty();
        }
    }

    private static void assertAllowedConstraints(
            PolicyDecision.DataConstraints constraints,
            SecurityRegressionFixtures.PolicyCase fixture) {
        assertThat(constraints.maxRows()).isEqualTo(fixture.expectedMaxRows());
        assertThat(constraints.maxCost()).isEqualTo(fixture.expectedMaxCost());
        assertThat(constraints.exportAllowed()).isEqualTo(fixture.expectedExportAllowed());
        assertThat(constraints.shareAllowed()).isEqualTo(fixture.expectedShareAllowed());
        if (fixture.expectedRowFilterField() == null) {
            assertThat(constraints.rowFilters()).isEmpty();
        } else {
            assertThat(constraints.rowFilters())
                    .singleElement()
                    .satisfies(
                            filter -> {
                                assertThat(filter.fieldId())
                                        .isEqualTo(fixture.expectedRowFilterField());
                                assertThat(filter.values())
                                        .containsExactlyElementsOf(
                                                fixture.expectedRowFilterValues());
                            });
        }
        List<String> maskTypes =
                constraints.columnMasks().stream()
                        .map(mask -> mask.maskType().name())
                        .distinct()
                        .toList();
        assertThat(maskTypes).containsExactly(fixture.expectedMaskType());
        assertThat(constraints.columnMasks())
                .extracting(PolicyDecision.ColumnMask::fieldId)
                .containsExactly("customer.phone");
    }

    private static Stream<Arguments> policyCases() {
        return SecurityRegressionFixtures.policyMatrix().cases().stream()
                .map(fixture -> Arguments.of(fixture.id(), fixture));
    }

    private static RequestContext requestContext(String caseId) {
        return new RequestContext(
                ContractVersions.V1,
                "security-regression-" + caseId,
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                Instant.parse("2026-07-28T06:00:00Z"),
                null);
    }
}
