package com.huaweidb.queryproxy.testing;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import tools.jackson.databind.ObjectMapper;

public final class ProxySecurityRegressionFixtures {

    private static final String RESOURCE = "/security-regression/v1/proxy-adversarial.v1.json";

    private ProxySecurityRegressionFixtures() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static List<ProxyCase> cases(String boundary) {
        try (InputStream input =
                ProxySecurityRegressionFixtures.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Missing Proxy security regression fixture");
            }
            ProxySuite suite = new ObjectMapper().readValue(input, ProxySuite.class);
            if (!"1.0".equals(suite.suiteVersion())) {
                throw new IllegalStateException("Unsupported Proxy security fixture version");
            }
            return suite.cases().stream()
                    .filter(fixture -> boundary.equals(fixture.boundary()))
                    .toList();
        } catch (IOException exception) {
            throw new IllegalStateException("Invalid Proxy security regression fixture", exception);
        }
    }

    public record ProxySuite(String suiteVersion, List<ProxyCase> cases) {}

    public record ProxyCase(
            String id, String boundary, String mutation, String expectedErrorCode) {}
}
