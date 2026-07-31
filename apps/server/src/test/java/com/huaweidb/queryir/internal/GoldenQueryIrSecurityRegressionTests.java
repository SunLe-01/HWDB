package com.huaweidb.queryir.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.securityregression.SecurityRegressionFixtures;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import com.huaweidb.testing.GoldenQueryCatalogFixtures;
import jakarta.validation.Validation;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.ObjectMapper;

class GoldenQueryIrSecurityRegressionTests {

    @ParameterizedTest(name = "[IR] {0}")
    @MethodSource("goldenCases")
    void validatesRecordedIrAtTheDeterministicBoundary(
            String id, SecurityRegressionFixtures.GoldenCase fixture) {
        AuthorizedSemanticCatalog catalog =
                GoldenQueryCatalogFixtures.authorizedCatalog(fixture.expectedPolicy());
        SemanticCatalogService catalogService =
                (version, subject, context) -> {
                    assertThat(version).isEqualTo("retail-sales-v1");
                    return catalog;
                };
        DeterministicQueryIrValidator validator =
                new DeterministicQueryIrValidator(
                        catalogService,
                        Validation.buildDefaultValidatorFactory().getValidator(),
                        new ObjectMapper(),
                        ignored -> java.util.Objects.requireNonNull(ignored));

        QueryValidationResult result =
                validator.validate(
                        fixture.recordedIr(),
                        fixture.subject().toSubjectContext(),
                        requestContext(id));

        assertThat(result.status().name())
                .as("[IR] %s", id)
                .isEqualTo(fixture.expectedValidation().status());
        assertThat(result.reasonCodes())
                .as("[IR] %s reason codes", id)
                .containsExactlyElementsOf(fixture.expectedValidation().reasonCodes());
        if (result.status() == QueryValidationResult.Status.VALID) {
            assertThat(result.normalizedIr()).isNotNull();
            assertThat(result.irHash()).hasSize(64);
            assertThat(result.policyVersion()).isEqualTo(GoldenQueryCatalogFixtures.POLICY_VERSION);
        } else {
            assertThat(result.normalizedIr()).isNull();
        }
    }

    private static Stream<Arguments> goldenCases() {
        return SecurityRegressionFixtures.goldenQueries().cases().stream()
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
