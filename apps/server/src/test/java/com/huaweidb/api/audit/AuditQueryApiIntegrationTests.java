package com.huaweidb.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "debug=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuditQueryApiIntegrationTests {

    private static final String ADMIN_PASSWORD = "test-Data-Admin-9sT6Aa3k";
    private static final String ANALYST_PASSWORD = "test-East-Analyst-7mQ2xR9v";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void dataAdministratorCanPageEvidenceWithoutDuplicates() throws Exception {
        String token = login("data_admin", ADMIN_PASSWORD);
        MvcResult first =
                mockMvc.perform(
                                get("/api/v1/audit/events")
                                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                                        .param("page_size", "1"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.events.length()").value(1))
                        .andExpect(jsonPath("$.next_cursor").isString())
                        .andReturn();
        JsonNode firstPage = objectMapper.readTree(first.getResponse().getContentAsByteArray());
        String firstEvent = firstPage.at("/events/0/event_id").asText();

        MvcResult second =
                mockMvc.perform(
                                get("/api/v1/audit/events")
                                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                                        .param("page_size", "1")
                                        .param("cursor", firstPage.path("next_cursor").asText()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.events.length()").value(1))
                        .andReturn();
        JsonNode secondPage = objectMapper.readTree(second.getResponse().getContentAsByteArray());

        assertThat(secondPage.at("/events/0/event_id").asText()).isNotEqualTo(firstEvent);
        assertThat(secondPage.toString())
                .doesNotContain("\"access_token\":", "\"refresh_token\":", ADMIN_PASSWORD);
    }

    @Test
    void analystCannotReadAnyAuditEvidence() throws Exception {
        String token = login("east_sales_analyst", ANALYST_PASSWORD);

        mockMvc.perform(
                        get("/api/v1/audit/events")
                                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error_code").value("AUTHORIZATION_DENIED"));
    }

    private String login(String username, String password) throws Exception {
        String body =
                """
                {"contract_version":"1.0","username":"%s","password":"%s"}
                """
                        .formatted(username, password);
        MvcResult result =
                mockMvc.perform(
                                post("/auth/dev/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsByteArray())
                .path("access_token")
                .asText();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
