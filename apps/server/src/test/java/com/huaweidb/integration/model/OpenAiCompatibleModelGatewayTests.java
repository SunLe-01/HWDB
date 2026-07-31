package com.huaweidb.integration.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.ModelGatewayProperties;
import com.huaweidb.config.ModelGatewayProperties.StructuredOutputMode;
import com.huaweidb.config.security.SecretValue;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.model.ModelGatewayException;
import com.huaweidb.model.ModelGatewayRequest;
import com.huaweidb.schema.AuthorizedSchemaContext;
import com.huaweidb.schema.RetrievedSchemaChunk;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class OpenAiCompatibleModelGatewayTests {

    private ObjectMapper objectMapper;
    private StubChatModel chatModel;
    private OpenAiCompatibleModelGateway gateway;
    private HuaweiDbProperties.LlmSettings llm;
    private JsonNode schema;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        chatModel = new StubChatModel();
        llm =
                new HuaweiDbProperties.LlmSettings(
                        "https://model.test.invalid/v1",
                        new SecretValue("test-only-LlmKey-8wR2mN7q"),
                        "test-model",
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5));
        try (var input =
                new ClassPathResource("jsonschema/query-ir.v1.schema.json").getInputStream()) {
            schema = objectMapper.readTree(input.readAllBytes());
        }
        gateway = gateway(StructuredOutputMode.JSON_SCHEMA);
    }

    @Test
    void requestsStrictJsonSchemaAndReturnsBoundCandidate() throws Exception {
        QueryIr candidate =
                new QueryIr(
                        ContractVersions.V1,
                        ContractVersions.V1,
                        "query-1",
                        "retail-v1",
                        List.of("metric:sales"),
                        List.of(),
                        List.of(),
                        100);
        Usage usage =
                new Usage() {
                    @Override
                    public Integer getPromptTokens() {
                        return 25;
                    }

                    @Override
                    public Integer getCompletionTokens() {
                        return 18;
                    }

                    @Override
                    public Object getNativeUsage() {
                        return null;
                    }
                };
        ChatResponse response =
                new ChatResponse(
                        List.of(
                                new Generation(
                                        new AssistantMessage(
                                                objectMapper.writeValueAsString(candidate)))),
                        ChatResponseMetadata.builder().model("test-model").usage(usage).build());
        chatModel.respondWith(response);

        var result = gateway.generate(request());

        assertThat(result.candidate()).isEqualTo(candidate);
        assertThat(result.usage().totalTokens()).isEqualTo(43);
        Prompt prompt = chatModel.lastPrompt();
        assertThat(prompt.getOptions())
                .isInstanceOfSatisfying(
                        OpenAiChatOptions.class,
                        options -> {
                            assertThat(options.getModel()).isEqualTo("test-model");
                            assertThat(options.getResponseFormat().getType())
                                    .isEqualTo(OpenAiChatModel.ResponseFormat.Type.JSON_SCHEMA);
                            assertThat(options.getResponseFormat().getJsonSchema())
                                    .contains("metric_ids");
                            assertThat(options.getTemperature()).isZero();
                        });
        assertThat(prompt.getUserMessage().getText())
                .contains(
                        "authorized_assets",
                        "authorized_metric_ids",
                        "authorized_dimension_ids",
                        "authorized_domain_ids",
                        "\"maximum_row_limit\":1000",
                        "metric:sales",
                        "dimension:ordered_at",
                        "retrieval_reasons",
                        "SEMANTIC_TERM",
                        "\"domain_id\":\"retail\"")
                .doesNotContain("secret-marker");
    }

    @Test
    void failsClosedForInvalidModelJson() {
        chatModel.respondWith(
                new ChatResponse(List.of(new Generation(new AssistantMessage("not-json")))));

        assertThatThrownBy(() -> gateway.generate(request()))
                .isInstanceOf(ModelGatewayException.class);
    }

    @Test
    void requestsJsonObjectWithSchemaInstructionsInCompatibilityMode() throws Exception {
        gateway = gateway(StructuredOutputMode.JSON_OBJECT);
        QueryIr candidate =
                new QueryIr(
                        ContractVersions.V1,
                        ContractVersions.V1,
                        "query-1",
                        "retail-v1",
                        List.of("metric:sales"),
                        List.of(),
                        List.of(),
                        100);
        chatModel.respondWith(
                new ChatResponse(
                        List.of(
                                new Generation(
                                        new AssistantMessage(
                                                objectMapper.writeValueAsString(candidate))))));

        assertThat(gateway.generate(request()).candidate()).isEqualTo(candidate);

        Prompt prompt = chatModel.lastPrompt();
        assertThat(prompt.getOptions())
                .isInstanceOfSatisfying(
                        OpenAiChatOptions.class,
                        options -> {
                            assertThat(options.getResponseFormat().getType())
                                    .isEqualTo(OpenAiChatModel.ResponseFormat.Type.JSON_OBJECT);
                            assertThat(options.getResponseFormat().getJsonSchema()).isNull();
                        });
        assertThat(prompt.getSystemMessage().getText())
                .contains(
                        "matching authorized domain",
                        "role-specific authorized ID lists",
                        "TABLE and COLUMN assets",
                        "Every READY metric query must include time_range",
                        "complete calendar periods",
                        "trusted server-computed ranking metadata",
                        "do not emit a METRIC ambiguity",
                        "maximum_row_limit",
                        "Never set clarification_state to REQUIRED without",
                        "Include optional fields",
                        "Query IR JSON Schema",
                        "\"metric_ids\"")
                .doesNotContain("test-only-LlmKey", "secret-marker");
        assertThat(prompt.getUserMessage().getText())
                .contains("authorized_assets", "metric:sales")
                .doesNotContain("test-only-LlmKey", "secret-marker");
    }

    private OpenAiCompatibleModelGateway gateway(StructuredOutputMode mode) {
        ModelGatewayProperties properties =
                new ModelGatewayProperties(
                        "query-ir-v1", mode, 2, Duration.ofSeconds(1), 1024, 0, BigDecimal.ZERO);
        return new OpenAiCompatibleModelGateway(
                llm,
                properties,
                objectMapper,
                Validation.buildDefaultValidatorFactory().getValidator(),
                chatModel,
                schema);
    }

    private static ModelGatewayRequest request() {
        AuthorizedSchemaContext context =
                new AuthorizedSchemaContext(
                        "retail-v1",
                        "1.2.0",
                        "policy-v1",
                        "a".repeat(64),
                        1_000,
                        List.of(),
                        List.of(
                                new RetrievedSchemaChunk(
                                        "metric:sales",
                                        "METRIC",
                                        "retail",
                                        "dataset:orders",
                                        null,
                                        "metric metric:sales name Sales Amount",
                                        BigDecimal.ONE,
                                        List.of("SEMANTIC_TERM")),
                                new RetrievedSchemaChunk(
                                        "dimension:ordered_at",
                                        "DIMENSION",
                                        "retail",
                                        "dataset:orders",
                                        "field:orders.ordered_at",
                                        "dimension dimension:ordered_at name Order Date",
                                        BigDecimal.ONE,
                                        List.of("SEMANTIC_TERM"))));
        return new ModelGatewayRequest("query-1", "sales amount", "retail-v1", "zh-CN", context);
    }

    private static final class StubChatModel implements ChatModel {

        private ChatResponse response;
        private Prompt lastPrompt;

        @Override
        public ChatResponse call(Prompt prompt) {
            lastPrompt = prompt;
            return response;
        }

        void respondWith(ChatResponse value) {
            response = value;
        }

        Prompt lastPrompt() {
            return lastPrompt;
        }
    }
}
