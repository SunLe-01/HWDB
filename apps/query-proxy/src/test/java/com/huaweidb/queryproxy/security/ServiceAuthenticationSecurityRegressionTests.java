package com.huaweidb.queryproxy.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.testing.ProxySecurityRegressionFixtures;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ServiceAuthenticationSecurityRegressionTests {

    @ParameterizedTest(name = "[PROXY] {0}")
    @MethodSource("authenticationCases")
    void rejectsUntrustedTamperedReplayedAndExpiredRequests(
            String id, ProxySecurityRegressionFixtures.ProxyCase fixture) {
        ServiceRequestAuthenticator authenticator =
                new ServiceRequestAuthenticator(
                        QueryProxyFixtures.properties(),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        byte[] originalBody = "{\"request_id\":\"request-1\"}".getBytes(StandardCharsets.UTF_8);
        Instant signedAt =
                "EXPIRED_TIMESTAMP".equals(fixture.mutation())
                        ? QueryProxyFixtures.NOW.minusSeconds(61)
                        : QueryProxyFixtures.NOW;
        String signature = sign("huaweidb-server", signedAt, originalBody);

        assertThatThrownBy(
                        () -> {
                            switch (fixture.mutation()) {
                                case "WRONG_IDENTITY" ->
                                        authenticator.authenticate(
                                                "browser",
                                                signedAt.toString(),
                                                signature,
                                                originalBody);
                                case "TAMPERED_BODY" ->
                                        authenticator.authenticate(
                                                "huaweidb-server",
                                                signedAt.toString(),
                                                signature,
                                                "{}".getBytes(StandardCharsets.UTF_8));
                                case "REPLAY" -> {
                                    authenticator.authenticate(
                                            "huaweidb-server",
                                            signedAt.toString(),
                                            signature,
                                            originalBody);
                                    authenticator.authenticate(
                                            "huaweidb-server",
                                            signedAt.toString(),
                                            signature,
                                            originalBody);
                                }
                                case "EXPIRED_TIMESTAMP" ->
                                        authenticator.authenticate(
                                                "huaweidb-server",
                                                signedAt.toString(),
                                                signature,
                                                originalBody);
                                default ->
                                        throw new IllegalArgumentException(
                                                "Unknown authentication mutation");
                            }
                        })
                .as("[PROXY] %s", id)
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.valueOf(fixture.expectedErrorCode()));
    }

    private static String sign(String identity, Instant timestamp, byte[] body) {
        return ServiceRequestSignature.sign(
                QueryProxyFixtures.SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                identity,
                timestamp,
                body);
    }

    private static Stream<Arguments> authenticationCases() {
        return ProxySecurityRegressionFixtures.cases("AUTH").stream()
                .map(fixture -> Arguments.of(fixture.id(), fixture));
    }
}
