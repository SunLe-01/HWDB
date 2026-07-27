package com.huaweidb.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SecretValueTests {

    private static final String TEST_SECRET = "test-only-9FC2wQ7zL4mV8pR6";

    @Test
    void redactsStringAndJsonRepresentations() {
        SecretValue value = new SecretValue(TEST_SECRET);

        assertThat(value.toString()).isEqualTo(SecretValue.REDACTED);
        assertThat(new ObjectMapper().writeValueAsString(value))
                .isEqualTo('"' + SecretValue.REDACTED + '"')
                .doesNotContain(TEST_SECRET);
        assertThat(value.reveal()).isEqualTo(TEST_SECRET);
    }

    @Test
    void rejectsKnownWeakSecrets() {
        assertThat(SecretPolicy.isStrong(new SecretValue("replace-with-secret-reference"), 16))
                .isFalse();
        assertThat(SecretPolicy.isStrong(new SecretValue("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"), 16))
                .isFalse();
        assertThat(SecretPolicy.isStrong(new SecretValue(TEST_SECRET), 16)).isTrue();
    }
}
