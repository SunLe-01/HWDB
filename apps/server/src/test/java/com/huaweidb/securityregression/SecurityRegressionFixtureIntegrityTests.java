package com.huaweidb.securityregression;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SecurityRegressionFixtureIntegrityTests {

    private static final Set<String> REQUIRED_STAGES = Set.of("IR", "POLICY", "AST", "PROXY");
    private static final Set<String> REQUIRED_FILES =
            Set.of(
                    "golden-queries.v1.json",
                    "policy-matrix.v1.json",
                    "ast-adversarial.v1.json",
                    "proxy-adversarial.v1.json");
    private static final Pattern FORBIDDEN_FIELD =
            Pattern.compile(
                    "\\\"(?:apiKey|api_key|password|credential|accessToken|refreshToken|"
                            + "resultRows|sql)\\\"\\s*:",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRET_VALUE =
            Pattern.compile("(?:sk-[A-Za-z0-9_-]{16,}|AKIA[0-9A-Z]{16})");

    @Test
    void locksManifestStagesFilesAndNormalizedHashes() {
        SecurityRegressionFixtures.SuiteManifest manifest = SecurityRegressionFixtures.manifest();

        assertThat(manifest.suiteVersion()).isEqualTo("1.0");
        assertThat(manifest.fixtureRevision()).isPositive();
        assertThat(manifest.deterministicOnly()).isTrue();
        assertThat(manifest.stages()).containsExactlyInAnyOrderElementsOf(REQUIRED_STAGES);
        assertThat(manifest.stages()).doesNotHaveDuplicates();
        assertThat(manifest.files())
                .extracting(SecurityRegressionFixtures.FixtureFile::path)
                .containsExactlyInAnyOrderElementsOf(REQUIRED_FILES)
                .doesNotHaveDuplicates();
        manifest.files()
                .forEach(
                        file ->
                                assertThat(normalizedSha256(file.path()))
                                        .as("normalized SHA-256 for %s", file.path())
                                        .isEqualTo(file.sha256()));
    }

    @Test
    void requiresEveryVersionedJsonToBeRegisteredInTheManifest() throws Exception {
        java.net.URL root = SecurityRegressionFixtures.class.getResource("/security-regression/v1");

        assertThat(root).isNotNull();
        assertThat(root.getProtocol()).isEqualTo("file");
        try (Stream<Path> files = Files.list(Path.of(root.toURI()))) {
            assertThat(
                            files.filter(path -> path.getFileName().toString().endsWith(".json"))
                                    .map(path -> path.getFileName().toString())
                                    .filter(name -> !"suite-manifest.v1.json".equals(name))
                                    .toList())
                    .containsExactlyInAnyOrderElementsOf(REQUIRED_FILES);
        }
    }

    @Test
    void parsesStrictTypedSuitesAndRejectsDuplicateCaseIds() {
        SecurityRegressionFixtures.GoldenSuite golden = SecurityRegressionFixtures.goldenQueries();
        SecurityRegressionFixtures.PolicySuite policy = SecurityRegressionFixtures.policyMatrix();
        SecurityRegressionFixtures.AstSuite ast = SecurityRegressionFixtures.astAdversarial();
        SecurityRegressionFixtures.ProxySuite proxy = SecurityRegressionFixtures.proxyAdversarial();

        assertThat(golden.suiteVersion()).isEqualTo("1.0");
        assertThat(policy.suiteVersion()).isEqualTo("1.0");
        assertThat(ast.suiteVersion()).isEqualTo("1.0");
        assertThat(proxy.suiteVersion()).isEqualTo("1.0");
        assertUniqueIds(
                Stream.of(
                                golden.cases().stream()
                                        .map(SecurityRegressionFixtures.GoldenCase::id),
                                policy.cases().stream()
                                        .map(SecurityRegressionFixtures.PolicyCase::id),
                                ast.cases().stream().map(SecurityRegressionFixtures.AstCase::id),
                                proxy.cases().stream()
                                        .map(SecurityRegressionFixtures.ProxyCase::id))
                        .flatMap(value -> value)
                        .toList());
    }

    @Test
    void keepsGoldenModelRecordingDeterministicAndFixturesSynthetic() {
        SecurityRegressionFixtures.GoldenSuite golden = SecurityRegressionFixtures.goldenQueries();

        assertThat(golden.recording().provider()).isEqualTo("deterministic-stub");
        assertThat(golden.recording().temperature()).isEqualTo("0");
        assertThat(golden.recording().model()).isNotBlank();
        assertThat(golden.recording().promptVersion()).isNotBlank();
        golden.cases()
                .forEach(
                        fixture -> {
                            assertThat(fixture.id()).matches("[a-z0-9][a-z0-9-]*");
                            assertThat(fixture.question()).isNotBlank();
                            assertThat(fixture.subject().subjectId()).startsWith("fixture-");
                            assertThat(fixture.expectedRetrievalAssets()).isNotEmpty();
                        });
        REQUIRED_FILES.forEach(
                file -> {
                    String json =
                            new String(
                                    SecurityRegressionFixtures.resourceBytes(file),
                                    StandardCharsets.UTF_8);
                    assertThat(FORBIDDEN_FIELD.matcher(json).find())
                            .as("forbidden sensitive fixture field in %s", file)
                            .isFalse();
                    assertThat(SECRET_VALUE.matcher(json).find())
                            .as("credential-like value in %s", file)
                            .isFalse();
                });
    }

    private static void assertUniqueIds(List<String> ids) {
        assertThat(ids).allMatch(id -> id != null && !id.isBlank());
        assertThat(new HashSet<>(ids)).hasSameSizeAs(ids);
    }

    private static String normalizedSha256(String fileName) {
        byte[] bytes = SecurityRegressionFixtures.resourceBytes(fileName);
        String normalized =
                new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
