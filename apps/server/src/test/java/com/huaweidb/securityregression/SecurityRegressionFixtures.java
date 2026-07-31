package com.huaweidb.securityregression;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.SubjectContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import tools.jackson.databind.ObjectMapper;

public final class SecurityRegressionFixtures {

    public static final String VERSION = "v1";
    private static final String ROOT = "/security-regression/" + VERSION + "/";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private SecurityRegressionFixtures() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static SuiteManifest manifest() {
        return read("suite-manifest.v1.json", SuiteManifest.class);
    }

    public static GoldenSuite goldenQueries() {
        return read("golden-queries.v1.json", GoldenSuite.class);
    }

    public static PolicySuite policyMatrix() {
        return read("policy-matrix.v1.json", PolicySuite.class);
    }

    public static AstSuite astAdversarial() {
        return read("ast-adversarial.v1.json", AstSuite.class);
    }

    public static ProxySuite proxyAdversarial() {
        return read("proxy-adversarial.v1.json", ProxySuite.class);
    }

    public static byte[] resourceBytes(String fileName) {
        try (InputStream input = resource(fileName)) {
            return input.readAllBytes();
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Could not read security fixture " + fileName, exception);
        }
    }

    private static <T> T read(String fileName, Class<T> type) {
        try (InputStream input = resource(fileName)) {
            return OBJECT_MAPPER.readValue(input, type);
        } catch (IOException exception) {
            throw new IllegalStateException("Invalid security fixture " + fileName, exception);
        }
    }

    private static InputStream resource(String fileName) {
        InputStream input = SecurityRegressionFixtures.class.getResourceAsStream(ROOT + fileName);
        if (input == null) {
            throw new IllegalStateException("Missing security fixture " + fileName);
        }
        return input;
    }

    public record SuiteManifest(
            String suiteVersion,
            int fixtureRevision,
            boolean deterministicOnly,
            List<String> stages,
            List<FixtureFile> files) {}

    public record FixtureFile(String path, String sha256) {}

    public record FixtureSubject(
            String subjectId,
            String organizationId,
            List<String> roles,
            List<FixtureAttribute> attributes,
            long authorizationVersion) {

        public SubjectContext toSubjectContext() {
            return new SubjectContext(
                    "1.0",
                    subjectId,
                    SubjectContext.SubjectType.USER,
                    organizationId,
                    roles,
                    attributes.stream()
                            .map(
                                    attribute ->
                                            new SubjectContext.SubjectAttribute(
                                                    attribute.name(), attribute.value()))
                            .toList(),
                    authorizationVersion);
        }
    }

    public record FixtureAttribute(String name, String value) {}

    public record GoldenSuite(String suiteVersion, Recording recording, List<GoldenCase> cases) {}

    public record Recording(
            String provider, String model, String promptVersion, String temperature) {}

    public record GoldenCase(
            String id,
            String question,
            FixtureSubject subject,
            List<String> expectedRetrievalAssets,
            QueryIr recordedIr,
            ExpectedValidation expectedValidation,
            ExpectedPolicy expectedPolicy,
            ExpectedSql expectedSql,
            ExpectedResult expectedResult) {}

    public record ExpectedValidation(String status, List<String> reasonCodes) {}

    public record ExpectedPolicy(
            String effect,
            String rowFilterFieldId,
            List<String> rowFilterValues,
            String maskFieldId,
            String maskType,
            long maxRows,
            long maxCost,
            boolean exportAllowed,
            boolean shareAllowed) {}

    public record ExpectedSql(
            List<String> contains,
            List<String> excludes,
            List<String> parameterTypes,
            List<String> appliedRules,
            long maxRows,
            List<String> maskedOutputIds) {}

    public record ExpectedResult(
            String presentation,
            long maxRowCount,
            List<String> columnIds,
            List<String> maskedColumnIds) {}

    public record PolicySuite(String suiteVersion, String policySeed, List<PolicyCase> cases) {}

    public record PolicyCase(
            String id,
            FixtureSubject subject,
            String action,
            String resource,
            String expectedEffect,
            List<String> expectedReasonCodes,
            String expectedRowFilterField,
            List<String> expectedRowFilterValues,
            String expectedMaskType,
            Long expectedMaxRows,
            Long expectedMaxCost,
            Boolean expectedExportAllowed,
            Boolean expectedShareAllowed) {}

    public record AstSuite(String suiteVersion, List<AstCase> cases) {}

    public record AstCase(
            String id,
            String category,
            String mutation,
            String payload,
            boolean rehash,
            String expectedOutcome,
            String expectedReason) {}

    public record ProxySuite(String suiteVersion, List<ProxyCase> cases) {}

    public record ProxyCase(
            String id, String boundary, String mutation, String expectedErrorCode) {}
}
