package com.huaweidb.api.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.requestcontext.RequestContextWebFilter;
import com.huaweidb.schema.SchemaAuthorizationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTests {

    private LocalValidatorFactoryBean validator;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RequestContextAccessor accessor = new RequestContextAccessor();
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc =
                MockMvcBuilders.standaloneSetup(new FailureController())
                        .setControllerAdvice(new GlobalExceptionHandler(accessor))
                        .setValidator(validator)
                        .addFilters(new RequestContextWebFilter(accessor))
                        .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    void returnsStableMachineReadableProblemDetail() throws Exception {
        mockMvc.perform(get("/test/failure/known").header("X-Request-ID", "known-request"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Request-ID", "known-request"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.type").value("urn:huaweidb:problem:datasource-error"))
                .andExpect(jsonPath("$.title").value("Data source request failed"))
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(
                        jsonPath("$.detail")
                                .value("The data source could not complete the request."))
                .andExpect(jsonPath("$.instance").value("/test/failure/known"))
                .andExpect(jsonPath("$.contract_version").value("1.0"))
                .andExpect(jsonPath("$.error_code").value("DATASOURCE_ERROR"))
                .andExpect(jsonPath("$.request_id").value("known-request"))
                .andExpect(jsonPath("$.trace_id").isString())
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void sanitizesUnexpectedExceptions() throws Exception {
        MvcResult result =
                mockMvc.perform(get("/test/failure/unexpected"))
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.error_code").value("INTERNAL_ERROR"))
                        .andExpect(
                                jsonPath("$.detail").value("The request could not be completed."))
                        .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(
                        "SELECT", "password", "secret", "jdbc:", "IllegalStateException", "stack");
    }

    @Test
    void mapsRequestBodyValidationToStableError() throws Exception {
        mockMvc.perform(
                        post("/test/failure/validation")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error_code").value("REQUEST_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.detail").value("The request is not valid."));
    }

    @Test
    void mapsSchemaAuthorizationAtTheApiBoundary() throws Exception {
        mockMvc.perform(get("/test/failure/schema-authorization"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error_code").value("AUTHORIZATION_DENIED"))
                .andExpect(jsonPath("$.detail").value("The requested operation is not permitted."));
    }

    @ParameterizedTest
    @MethodSource("errorStatuses")
    void mapsEveryPublishedErrorCodeToAnExplicitStatus(ErrorCode code, int expectedStatus) {
        assertThat(new ApiException(code).status().value()).isEqualTo(expectedStatus);
    }

    private static Stream<Arguments> errorStatuses() {
        return Stream.of(
                Arguments.of(ErrorCode.AUTHENTICATION_FAILED, 401),
                Arguments.of(ErrorCode.AUTHORIZATION_DENIED, 403),
                Arguments.of(ErrorCode.SEMANTIC_AMBIGUITY, 422),
                Arguments.of(ErrorCode.QUERY_IR_INVALID, 422),
                Arguments.of(ErrorCode.SQL_POLICY_REJECTED, 403),
                Arguments.of(ErrorCode.QUERY_CANCELLED, 409),
                Arguments.of(ErrorCode.QUERY_STATE_CONFLICT, 409),
                Arguments.of(ErrorCode.IDEMPOTENCY_CONFLICT, 409),
                Arguments.of(ErrorCode.QUERY_TIMEOUT, 504),
                Arguments.of(ErrorCode.DATASOURCE_ERROR, 502),
                Arguments.of(ErrorCode.MODEL_ERROR, 502),
                Arguments.of(ErrorCode.REQUEST_VALIDATION_FAILED, 400),
                Arguments.of(ErrorCode.RESOURCE_NOT_FOUND, 404),
                Arguments.of(ErrorCode.INTERNAL_ERROR, 500));
    }

    @RestController
    private static final class FailureController {

        @GetMapping("/test/failure/known")
        void known() {
            throw new ApiException(ErrorCode.DATASOURCE_ERROR);
        }

        @GetMapping("/test/failure/unexpected")
        void unexpected() {
            throw new IllegalStateException(
                    "SELECT * FROM secrets WHERE password='secret'; jdbc:postgresql://internal");
        }

        @GetMapping("/test/failure/schema-authorization")
        void schemaAuthorization() {
            throw new SchemaAuthorizationException();
        }

        @PostMapping("/test/failure/validation")
        ValidationRequest validation(@Valid @RequestBody ValidationRequest request) {
            return request;
        }
    }

    private record ValidationRequest(@NotBlank String name) {}
}
