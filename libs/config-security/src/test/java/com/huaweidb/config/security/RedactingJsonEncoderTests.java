package com.huaweidb.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class RedactingJsonEncoderTests {

    @Test
    void emitsStructuredJsonWithAllowlistedMdcAndRedactedMessages() {
        LoggerContext context = new LoggerContext();
        LoggingEvent event =
                new LoggingEvent(
                        getClass().getName(),
                        context.getLogger("test.logger"),
                        Level.INFO,
                        "Authorization: Bearer testToken user@example.com",
                        null,
                        null);
        event.setMDCPropertyMap(
                Map.of("request_id", "request-1", "authorization", "Bearer hidden"));

        RedactingJsonEncoder encoder = new RedactingJsonEncoder();
        encoder.setContext(context);
        encoder.setService("test-service");
        encoder.start();

        String output = new String(encoder.encode(event), StandardCharsets.UTF_8);
        JsonNode document = new ObjectMapper().readTree(output);

        assertThat(document.path("service").asText()).isEqualTo("test-service");
        assertThat(document.path("request_id").asText()).isEqualTo("request-1");
        assertThat(document.has("authorization")).isFalse();
        assertThat(output).doesNotContain("testToken", "user@example.com", "Bearer hidden");
    }
}
