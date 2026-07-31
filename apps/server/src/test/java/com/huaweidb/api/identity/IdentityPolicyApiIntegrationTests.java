package com.huaweidb.api.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "debug=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityPolicyApiIntegrationTests {

    private static final String EAST_PASSWORD = "test-East-Analyst-7mQ2xR9v";
    private static final String SOUTH_PASSWORD = "test-South-Manager-4nR8xP2v";
    private static final String ADMIN_PASSWORD = "test-Data-Admin-9sT6Aa3k";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Autowired
    @Qualifier("auditDataSource")
    private HikariDataSource auditDataSource;

    @Test
    void rejectsMissingTamperedAndIncorrectCredentials() throws Exception {
        mockMvc.perform(get("/api/v1/identity/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("AUTHENTICATION_FAILED"))
                .andExpect(jsonPath("$.request_id").isString());

        mockMvc.perform(
                        post("/auth/dev/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson("east_sales_analyst", "incorrect-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("AUTHENTICATION_FAILED"));

        JsonNode tokens = login("east_sales_analyst", EAST_PASSWORD);
        String tampered = tokens.path("access_token").asText() + "x";
        mockMvc.perform(
                        get("/api/v1/identity/me")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("AUTHENTICATION_FAILED"));
    }

    @Test
    void resolvesTrustedSubjectAndRejectsClientReportedAttributes() throws Exception {
        JsonNode tokens = login("east_sales_analyst", EAST_PASSWORD);
        String accessToken = tokens.path("access_token").asText();

        mockMvc.perform(
                        get("/api/v1/identity/me")
                                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject_id").value("usr-east-analyst"))
                .andExpect(jsonPath("$.organization_id").value("org-east-sales"))
                .andExpect(jsonPath("$.roles[0]").value("SALES_ANALYST"))
                .andExpect(jsonPath("$.attributes[2].name").value("region"))
                .andExpect(jsonPath("$.attributes[2].value").value("EAST"))
                .andExpect(jsonPath("$.authorization_version").value(1));

        mockMvc.perform(
                        post("/api/v1/policies/evaluate")
                                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "contract_version":"1.0",
                                          "action":"QUERY",
                                          "resource":"domain:retail_sales",
                                          "role":"DATA_ADMIN",
                                          "region":"GLOBAL"
                                        }
                                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error_code").value("REQUEST_VALIDATION_FAILED"));
    }

    @Test
    void returnsDifferentDeterministicConstraintsForSyntheticUsers() throws Exception {
        JsonNode east =
                evaluate(
                        login("east_sales_analyst", EAST_PASSWORD), "QUERY", "domain:retail_sales");
        assertThat(east.path("effect").asText()).isEqualTo("ALLOW");
        assertThat(east.at("/data_constraints/row_filters/0/values/0").asText()).isEqualTo("EAST");
        assertThat(east.at("/data_constraints/column_masks/0/mask_type").asText())
                .isEqualTo("REDACT");
        assertThat(east.at("/data_constraints/max_rows").asLong()).isEqualTo(1000);
        assertThat(east.at("/data_constraints/export_allowed").asBoolean()).isFalse();

        JsonNode south =
                evaluate(
                        login("south_region_manager", SOUTH_PASSWORD),
                        "QUERY",
                        "domain:retail_sales");
        assertThat(south.at("/data_constraints/row_filters/0/values/0").asText())
                .isEqualTo("SOUTH");
        assertThat(south.at("/data_constraints/column_masks/0/mask_type").asText())
                .isEqualTo("LAST4");
        assertThat(south.at("/data_constraints/max_rows").asLong()).isEqualTo(5000);
        assertThat(south.at("/data_constraints/export_allowed").asBoolean()).isTrue();
        assertThat(south.at("/data_constraints/share_allowed").asBoolean()).isFalse();

        JsonNode admin =
                evaluate(login("data_admin", ADMIN_PASSWORD), "AUDIT", "domain:governance");
        assertThat(admin.path("effect").asText()).isEqualTo("ALLOW");
        assertThat(admin.path("policy_version").asText()).isEqualTo("local-v1");

        JsonNode analystExport =
                evaluate(
                        login("east_sales_analyst", EAST_PASSWORD),
                        "EXPORT",
                        "domain:retail_sales");
        assertThat(analystExport.path("effect").asText()).isEqualTo("DENY");
        assertThat(analystExport.path("reason_codes").get(0).asText())
                .isEqualTo("DENY_RBAC_EXPLICIT");
    }

    @Test
    void rotatesRefreshTokensAndRevokesFamilyOnReplay() throws Exception {
        JsonNode initial = login("east_sales_analyst", EAST_PASSWORD);
        String initialRefresh = initial.path("refresh_token").asText();

        JsonNode rotated = refresh(initialRefresh, status().isOk());
        assertThat(rotated.path("refresh_token").asText()).isNotEqualTo(initialRefresh);

        refresh(initialRefresh, status().isUnauthorized());
        mockMvc.perform(
                        get("/api/v1/identity/me")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        bearer(rotated.path("access_token").asText())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("AUTHENTICATION_FAILED"));
    }

    @Test
    void logoutInvalidatesAccessTokenAndWritesAuditEvidence() throws Exception {
        JsonNode tokens = login("south_region_manager", SOUTH_PASSWORD);
        String accessToken = tokens.path("access_token").asText();

        mockMvc.perform(
                        post("/api/v1/auth/logout")
                                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(refreshJson(tokens.path("refresh_token").asText())))
                .andExpect(status().isNoContent());
        mockMvc.perform(
                        get("/api/v1/identity/me")
                                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken)))
                .andExpect(status().isUnauthorized());

        Integer count =
                new JdbcTemplate(auditDataSource)
                        .queryForObject(
                                "SELECT COUNT(*) FROM audit.audit_events"
                                        + " WHERE event_type IN"
                                        + " ('AUTHENTICATION', 'AUTHORIZATION')",
                                Integer.class);
        assertThat(count).isPositive();
    }

    private JsonNode login(String username, String password) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/auth/dev/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(loginJson(username, password)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.token_type").value("Bearer"))
                        .andExpect(jsonPath("$.access_token").isString())
                        .andExpect(jsonPath("$.refresh_token").isString())
                        .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private JsonNode evaluate(JsonNode tokens, String action, String resource) throws Exception {
        String json =
                """
                {"contract_version":"1.0","action":"%s","resource":"%s"}
                """
                        .formatted(action, resource);
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/policies/evaluate")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                bearer(tokens.path("access_token").asText()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(json))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private JsonNode refresh(
            String refreshToken, org.springframework.test.web.servlet.ResultMatcher expectedStatus)
            throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/refresh")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(refreshJson(refreshToken)))
                        .andExpect(expectedStatus)
                        .andReturn();
        return result.getResponse().getContentAsByteArray().length == 0
                ? objectMapper.createObjectNode()
                : objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private static String loginJson(String username, String password) {
        return """
                {"contract_version":"1.0","username":"%s","password":"%s"}
                """
                .formatted(username, password);
    }

    private static String refreshJson(String refreshToken) {
        return """
                {"contract_version":"1.0","refresh_token":"%s"}
                """
                .formatted(refreshToken);
    }

    private static String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }
}
