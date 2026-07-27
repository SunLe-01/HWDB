package com.huaweidb.requestcontext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huaweidb.contracts.v1.RequestContext;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class RequestContextWebFilterTests {

    private static final String TRACE_ID = "0123456789abcdef0123456789abcdef";

    private RequestContextAccessor accessor;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        accessor = new RequestContextAccessor();
        RequestContextWebFilter filter =
                new RequestContextWebFilter(
                        accessor,
                        Clock.fixed(Instant.parse("2026-07-27T10:15:30Z"), ZoneOffset.UTC),
                        new java.security.SecureRandom());
        mockMvc =
                MockMvcBuilders.standaloneSetup(new ContextController(accessor))
                        .addFilters(filter)
                        .build();
    }

    @Test
    void propagatesValidatedRequestAndW3cTraceIdentifiers() throws Exception {
        String responseBody =
                mockMvc.perform(
                                get("/test/context")
                                        .header("X-Request-ID", "request-123")
                                        .header(
                                                "traceparent",
                                                "00-" + TRACE_ID + "-0123456789abcdef-01")
                                        .header("Accept-Language", "zh-CN"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("X-Request-ID", "request-123"))
                        .andExpect(header().string("X-Trace-ID", TRACE_ID))
                        .andExpect(jsonPath("$.contract_version").value("1.0"))
                        .andExpect(jsonPath("$.request_id").value("request-123"))
                        .andExpect(jsonPath("$.trace_id").value(TRACE_ID))
                        .andExpect(jsonPath("$.caller").value("ANONYMOUS_HTTP"))
                        .andExpect(jsonPath("$.locale").value("zh-CN"))
                        .andExpect(jsonPath("$.requested_at").value("2026-07-27T10:15:30Z"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(responseBody).contains("\"session_id\":null");
        assertThat(accessor.current()).isEmpty();
        assertThat(accessor.currentOpenTelemetryContext()).isEmpty();
        assertThat(MDC.get("request_id")).isNull();
        assertThat(MDC.get("trace_id")).isNull();
    }

    @Test
    void replacesUnsafeRequestIdentifierInsteadOfReflectingIt() throws Exception {
        String unsafe = "../../password=secret";

        String generated =
                mockMvc.perform(get("/test/context").header("X-Request-ID", unsafe))
                        .andExpect(status().isOk())
                        .andExpect(header().exists("X-Trace-ID"))
                        .andReturn()
                        .getResponse()
                        .getHeader("X-Request-ID");

        assertThat(generated).isNotEqualTo(unsafe).matches("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    }

    @Test
    void replacesAmbiguousDuplicateRequestIdentifiers() throws Exception {
        String generated =
                mockMvc.perform(
                                get("/test/context")
                                        .header("X-Request-ID", "first-request", "second-request"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getHeader("X-Request-ID");

        assertThat(generated).isNotIn("first-request", "second-request");
    }

    @Test
    void restoresNestedContextAndMdcValues() {
        RequestContext outer = context("outer-request", "11111111111111111111111111111111");
        RequestContext inner = context("inner-request", "22222222222222222222222222222222");

        try (var outerScope = accessor.bind(outer)) {
            assertThat(accessor.requireCurrent()).isEqualTo(outer);
            assertThat(accessor.currentOpenTelemetryContext()).contains(outer);
            try (var innerScope = accessor.bind(inner)) {
                assertThat(accessor.requireCurrent()).isEqualTo(inner);
                assertThat(MDC.get("request_id")).isEqualTo("inner-request");
            }
            assertThat(accessor.requireCurrent()).isEqualTo(outer);
            assertThat(MDC.get("request_id")).isEqualTo("outer-request");
        }

        assertThat(accessor.current()).isEmpty();
        assertThat(MDC.get("request_id")).isNull();
    }

    private static RequestContext context(String requestId, String traceId) {
        return new RequestContext(
                "1.0", requestId, traceId, RequestContext.Caller.TEST, "en", Instant.EPOCH, null);
    }

    @RestController
    private static final class ContextController {

        private final RequestContextAccessor accessor;

        private ContextController(RequestContextAccessor accessor) {
            this.accessor = accessor;
        }

        @GetMapping("/test/context")
        RequestContext context() {
            RequestContext current = accessor.requireCurrent();
            if (!accessor.currentOpenTelemetryContext().filter(current::equals).isPresent()) {
                throw new IllegalStateException("OpenTelemetry request context is missing");
            }
            return current;
        }
    }
}
