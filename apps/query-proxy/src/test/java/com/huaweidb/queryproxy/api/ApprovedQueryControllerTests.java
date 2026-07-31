package com.huaweidb.queryproxy.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryCancellationRequest;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.queryproxy.execution.QueryExecutionAuditLogger;
import com.huaweidb.queryproxy.execution.QueryProxyService;
import com.huaweidb.queryproxy.execution.RunningQueryRegistry;
import com.huaweidb.queryproxy.security.ServiceRequestAuthenticator;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.ApprovedQueryVerifier;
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

class ApprovedQueryControllerTests {

    private ObjectMapper objectMapper;
    private MockMvc mockMvc;
    private QueryExecutionAuditLogger auditLogger;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        QueryProxyService service = mock(QueryProxyService.class);
        auditLogger = mock(QueryExecutionAuditLogger.class);
        when(service.execute(any())).thenAnswer(invocation -> result(invocation.getArgument(0)));
        ApprovedQueryController controller =
                new ApprovedQueryController(
                        new ServiceRequestAuthenticator(QueryProxyFixtures.properties()),
                        new ApprovedQueryVerifier(QueryProxyFixtures.properties()),
                        service,
                        new RunningQueryRegistry(),
                        auditLogger,
                        objectMapper,
                        Validation.buildDefaultValidatorFactory().getValidator());
        mockMvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .setControllerAdvice(new QueryProxyExceptionHandler())
                        .build();
    }

    @Test
    void rejectsBrowserRequestBeforeDeserializingBody() throws Exception {
        mockMvc.perform(
                        post("/internal/v1/queries/execute")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{not-json}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("SERVICE_AUTHENTICATION_FAILED"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void acceptsSignedApprovedQueryAndRejectsReplay() throws Exception {
        Instant issuedAt = Instant.now();
        ExecuteApprovedQuery request = withTimes(QueryProxyFixtures.approvedRequest(), issuedAt);
        byte[] body = objectMapper.writeValueAsBytes(request);
        String signature = signature(body, issuedAt);

        mockMvc.perform(signed(body, issuedAt, signature))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.request_id").value(request.requestId()))
                .andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(signed(body, issuedAt, signature))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("SERVICE_AUTHENTICATION_FAILED"));
    }

    @Test
    void rejectsForgedAstHashAfterValidServiceAuthentication() throws Exception {
        Instant issuedAt = Instant.now();
        ExecuteApprovedQuery request =
                withHashAndTimes(QueryProxyFixtures.approvedRequest(), "b".repeat(64), issuedAt);
        byte[] body = objectMapper.writeValueAsBytes(request);

        mockMvc.perform(signed(body, issuedAt, signature(body, issuedAt)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error_code").value("SQL_POLICY_REJECTED"));
    }

    @Test
    void authenticatesIdempotentCancellationAndRejectsReplay() throws Exception {
        Instant issuedAt = Instant.now();
        QueryCancellationRequest request =
                new QueryCancellationRequest(
                        ContractVersions.V1,
                        "cancel-request-1",
                        "0123456789abcdef0123456789abcdef",
                        "request-1",
                        "query-1",
                        "huaweidb-server",
                        issuedAt,
                        issuedAt.plusSeconds(60));
        byte[] body = objectMapper.writeValueAsBytes(request);
        String signature = signature(body, issuedAt);

        mockMvc.perform(signed("/internal/v1/queries/cancel", body, issuedAt, signature))
                .andExpect(status().isNoContent())
                .andExpect(header().string("X-Request-ID", request.requestId()))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(auditLogger).cancellation(request, false);
        mockMvc.perform(signed("/internal/v1/queries/cancel", body, issuedAt, signature))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("SERVICE_AUTHENTICATION_FAILED"));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder signed(
            byte[] body, Instant issuedAt, String signature) {
        return signed("/internal/v1/queries/execute", body, issuedAt, signature);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder signed(
            String path, byte[] body, Instant issuedAt, String signature) {
        return post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ApprovedQueryController.SERVICE_IDENTITY_HEADER, "huaweidb-server")
                .header(ApprovedQueryController.TIMESTAMP_HEADER, issuedAt.toString())
                .header(ApprovedQueryController.SIGNATURE_HEADER, signature)
                .content(body);
    }

    private static String signature(byte[] body, Instant issuedAt) {
        return ServiceRequestSignature.sign(
                QueryProxyFixtures.SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                "huaweidb-server",
                issuedAt,
                body);
    }

    private static ApprovedQueryResult result(
            com.huaweidb.queryproxy.verification.VerifiedQuery verified) {
        Instant now = Instant.now();
        QueryResult queryResult =
                new QueryResult(
                        ContractVersions.V1,
                        verified.request().queryId(),
                        now,
                        QueryResult.Presentation.TABLE,
                        null,
                        List.of(),
                        List.of());
        return new ApprovedQueryResult(
                ContractVersions.V1,
                verified.request().requestId(),
                verified.request().queryId(),
                now,
                queryResult,
                new ApprovedQueryResult.ExecutionSummary("test-mysql", 0, 1, null, false),
                false);
    }

    private static ExecuteApprovedQuery withTimes(ExecuteApprovedQuery source, Instant issuedAt) {
        return withHashAndTimes(source, source.astHash(), issuedAt);
    }

    private static ExecuteApprovedQuery withHashAndTimes(
            ExecuteApprovedQuery source, String astHash, Instant issuedAt) {
        return new ExecuteApprovedQuery(
                source.contractVersion(),
                source.requestId(),
                source.traceId(),
                source.queryId(),
                source.serviceIdentity(),
                source.subjectId(),
                source.domainId(),
                source.semanticModelVersion(),
                source.policyVersion(),
                source.irHash(),
                astHash,
                source.sql(),
                source.parameters(),
                source.referencedTables(),
                source.referencedColumns(),
                source.allowedFunctions(),
                source.maskedOutputIds(),
                source.timeoutMs(),
                source.maxRows(),
                source.maxCost(),
                issuedAt,
                issuedAt.plusSeconds(60));
    }
}
