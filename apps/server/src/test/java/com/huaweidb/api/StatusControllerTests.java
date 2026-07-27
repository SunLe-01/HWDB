package com.huaweidb.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.requestcontext.RequestContextWebFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class StatusControllerTests {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RequestContextAccessor accessor = new RequestContextAccessor();
        mockMvc =
                MockMvcBuilders.standaloneSetup(new StatusController(accessor))
                        .addFilters(new RequestContextWebFilter(accessor))
                        .build();
    }

    @Test
    void returnsBaselineHealthStatus() throws Exception {
        mockMvc.perform(get("/healthz").header("X-Request-ID", "health-request"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("X-Request-ID", "health-request"))
                .andExpect(header().exists("X-Trace-ID"))
                .andExpect(jsonPath("$.contract_version").value("1.0"))
                .andExpect(jsonPath("$.service").value("huaweidb-server"))
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.version").value("0.1.0"))
                .andExpect(jsonPath("$.request_id").value("health-request"));
    }

    @Test
    void exposesVersionedStatusContract() throws Exception {
        mockMvc.perform(get("/api/v1/status").header("X-Request-ID", "status-request"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("huaweidb-server"))
                .andExpect(jsonPath("$.request_id").value("status-request"));
    }
}
