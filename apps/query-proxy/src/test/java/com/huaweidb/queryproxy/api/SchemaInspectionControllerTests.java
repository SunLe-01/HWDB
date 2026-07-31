package com.huaweidb.queryproxy.api;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.SchemaInspectionRequest;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.queryproxy.schema.PhysicalSchemaInspector;
import com.huaweidb.queryproxy.security.ServiceRequestAuthenticator;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import jakarta.validation.Validation;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

class SchemaInspectionControllerTests {

    private ObjectMapper objectMapper;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        PhysicalSchemaInspector inspector = mock(PhysicalSchemaInspector.class);
        when(inspector.inspect("test-mysql"))
                .thenReturn(
                        new PhysicalSchemaSnapshot(
                                ContractVersions.V1,
                                "test-mysql",
                                "a".repeat(64),
                                Instant.EPOCH,
                                List.of()));
        SchemaInspectionController controller =
                new SchemaInspectionController(
                        new ServiceRequestAuthenticator(QueryProxyFixtures.properties()),
                        inspector,
                        objectMapper,
                        Validation.buildDefaultValidatorFactory().getValidator());
        mockMvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new QueryProxyExceptionHandler())
                        .build();
    }

    @Test
    void authenticatesExactBytesBeforeInspectingSchema() throws Exception {
        Instant issuedAt = Instant.now();
        SchemaInspectionRequest request =
                new SchemaInspectionRequest(
                        ContractVersions.V1,
                        "schema-request-1",
                        "0123456789abcdef0123456789abcdef",
                        "huaweidb-server",
                        "test-mysql",
                        issuedAt,
                        issuedAt.plusSeconds(60));
        byte[] body = objectMapper.writeValueAsBytes(request);
        String signature =
                ServiceRequestSignature.sign(
                        QueryProxyFixtures.SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                        request.serviceIdentity(),
                        issuedAt,
                        body);

        mockMvc.perform(
                        post("/internal/v1/schema/inspect")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header(
                                        ApprovedQueryController.SERVICE_IDENTITY_HEADER,
                                        request.serviceIdentity())
                                .header(
                                        ApprovedQueryController.TIMESTAMP_HEADER,
                                        issuedAt.toString())
                                .header(ApprovedQueryController.SIGNATURE_HEADER, signature)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_fingerprint").value("a".repeat(64)))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void rejectsUnsignedInspectionBeforeParsingBody() throws Exception {
        mockMvc.perform(
                        post("/internal/v1/schema/inspect")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{not-json}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("SERVICE_AUTHENTICATION_FAILED"));
    }
}
