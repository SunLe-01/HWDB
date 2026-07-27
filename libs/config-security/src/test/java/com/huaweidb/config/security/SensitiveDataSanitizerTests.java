package com.huaweidb.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SensitiveDataSanitizerTests {

    @Test
    void redactsHeadersKeysDatabaseUrlsAndPersonalData() {
        String input =
                "Authorization: Bearer sampleToken.123 Cookie=session=abc "
                        + "api_key="
                        + "sk-"
                        + "testOnlySecretValue123 password=hunter2 "
                        + "jdbc:mysql://db/demo?password=db-secret "
                        + "mysql://reader:pass@db/demo user@example.com 13800138000 "
                        + "DATABASE_PASSWORD=db-password LLM_API_KEY=model-key "
                        + "JWT_SIGNING_KEY=jwt-value SERVICE_SIGNING_KEY=service-value";

        String sanitized = SensitiveDataSanitizer.sanitize(input);

        assertThat(sanitized)
                .doesNotContain(
                        "sampleToken",
                        "session=abc",
                        "testOnlySecretValue123",
                        "hunter2",
                        "db-secret",
                        "reader:pass",
                        "user@example.com",
                        "13800138000",
                        "db-password",
                        "model-key",
                        "jwt-value",
                        "service-value")
                .contains(SecretValue.REDACTED);
    }

    @Test
    void handlesNullAndNonSensitiveMessages() {
        assertThat(SensitiveDataSanitizer.sanitize(null)).isNull();
        assertThat(SensitiveDataSanitizer.sanitize("query completed")).isEqualTo("query completed");
    }
}
