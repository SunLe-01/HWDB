package com.huaweidb.config;

import com.openai.core.Timeout;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ModelGatewayClientConfiguration {

    @Bean
    OpenAiHttpClientBuilderCustomizer modelGatewayHttpClientBuilderCustomizer(
            HuaweiDbProperties properties) {
        HuaweiDbProperties.LlmSettings llm = properties.llm();
        Timeout timeout =
                Timeout.builder()
                        .connect(llm.connectTimeout())
                        .read(llm.readTimeout())
                        .write(llm.readTimeout())
                        .request(llm.readTimeout())
                        .build();
        return builder -> builder.timeout(timeout);
    }
}
