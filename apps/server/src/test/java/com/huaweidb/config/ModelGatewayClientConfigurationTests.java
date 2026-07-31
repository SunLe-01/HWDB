package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.config.security.SecretValue;
import java.lang.reflect.Field;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;

class ModelGatewayClientConfigurationTests {

    @Test
    void appliesBoundedLlmTimeoutsToTheOpenAiHttpClient() throws Exception {
        Duration connectTimeout = Duration.ofSeconds(2);
        Duration readTimeout = Duration.ofSeconds(3);
        HuaweiDbProperties properties =
                new HuaweiDbProperties(
                        HuaweiDbProperties.RuntimeEnvironment.TEST,
                        null,
                        null,
                        null,
                        new HuaweiDbProperties.LlmSettings(
                                "https://model.test.invalid/v1",
                                new SecretValue("test-only-LlmKey-8wR2mN7q"),
                                "test-model",
                                connectTimeout,
                                readTimeout),
                        null,
                        null,
                        null,
                        null);

        OpenAiHttpClientBuilderCustomizer customizer =
                new ModelGatewayClientConfiguration()
                        .modelGatewayHttpClientBuilderCustomizer(properties);
        var builder = org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient.builder();
        customizer.customize(builder);

        Field timeoutField = builder.getClass().getDeclaredField("timeout");
        timeoutField.setAccessible(true);
        var timeout = (com.openai.core.Timeout) timeoutField.get(builder);
        assertThat(timeout.connect()).isEqualTo(connectTimeout);
        assertThat(timeout.read()).isEqualTo(readTimeout);
        assertThat(timeout.write()).isEqualTo(readTimeout);
        assertThat(timeout.request()).isEqualTo(readTimeout);
    }
}
