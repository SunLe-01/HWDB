package com.huaweidb.queryproxy.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ServiceRequestAuthenticatorTests {

    @Test
    void verifiesRawBodyAndRejectsReplay() {
        ServiceRequestAuthenticator authenticator =
                new ServiceRequestAuthenticator(
                        QueryProxyFixtures.properties(),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        byte[] body = "{\"request_id\":\"request-1\"}".getBytes(StandardCharsets.UTF_8);
        String signature =
                ServiceRequestSignature.sign(
                        QueryProxyFixtures.SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                        "huaweidb-server",
                        QueryProxyFixtures.NOW,
                        body);

        assertThat(
                        authenticator.authenticate(
                                "huaweidb-server",
                                QueryProxyFixtures.NOW.toString(),
                                signature,
                                body))
                .isEqualTo(QueryProxyFixtures.NOW);
        assertThatThrownBy(
                        () ->
                                authenticator.authenticate(
                                        "huaweidb-server",
                                        QueryProxyFixtures.NOW.toString(),
                                        signature,
                                        body))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVICE_AUTHENTICATION_FAILED);
    }

    @Test
    void rejectsWrongIdentityTimestampAndBody() {
        ServiceRequestAuthenticator authenticator =
                new ServiceRequestAuthenticator(
                        QueryProxyFixtures.properties(),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        String signature =
                ServiceRequestSignature.sign(
                        QueryProxyFixtures.SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                        "huaweidb-server",
                        QueryProxyFixtures.NOW,
                        body);

        assertThatThrownBy(
                        () ->
                                authenticator.authenticate(
                                        "browser",
                                        QueryProxyFixtures.NOW.toString(),
                                        signature,
                                        body))
                .isInstanceOf(QueryProxyException.class);
        assertThatThrownBy(
                        () ->
                                authenticator.authenticate(
                                        "huaweidb-server",
                                        QueryProxyFixtures.NOW.minusSeconds(61).toString(),
                                        signature,
                                        body))
                .isInstanceOf(QueryProxyException.class);
        assertThatThrownBy(
                        () ->
                                authenticator.authenticate(
                                        "huaweidb-server",
                                        QueryProxyFixtures.NOW.toString(),
                                        signature,
                                        "{ }".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(QueryProxyException.class);
    }
}
