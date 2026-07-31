package com.huaweidb.queryexecution.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.security.SecretValue;
import com.huaweidb.contracts.v1.ApprovedQueryResult;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import com.huaweidb.contracts.v1.QueryCancellationRequest;
import com.huaweidb.contracts.v1.QueryResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.querycompiler.CompiledQuery;
import com.huaweidb.queryexecution.QueryExecutionException;
import com.huaweidb.sqlpolicy.ApprovedSql;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class HttpQueryExecutionGatewayTests {

    private static final Instant NOW = Instant.parse("2026-07-28T07:00:00Z");
    private static final String SIGNING_KEY = "test-only-Service-7mQ2xR9vK4nT8pW5";
    private static final String APPROVED_AST_HASH = "b".repeat(64);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<AuditRecord> auditRecords = new ArrayList<>();
    private MockRestServiceServer server;
    private HttpQueryExecutionGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        AuditRecorder auditRecorder = auditRecords::add;
        gateway =
                new HttpQueryExecutionGateway(
                        properties(),
                        objectMapper,
                        auditRecorder,
                        builder.baseUrl("http://127.0.0.1:8081").build(),
                        Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void signsExactRequestBytesAndAuditsApprovedAstHash() throws Exception {
        AtomicReference<byte[]> sentBody = new AtomicReference<>();
        server.expect(requestTo("http://127.0.0.1:8081/internal/v1/queries/execute"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-HuaweiDB-Service-Identity", "huaweidb-server"))
                .andExpect(header("X-HuaweiDB-Timestamp", NOW.toString()))
                .andExpect(
                        request -> {
                            byte[] body = readBody(request.getBody());
                            sentBody.set(body);
                            String signature =
                                    request.getHeaders().getFirst("X-HuaweiDB-Signature");
                            assertThat(
                                            ServiceRequestSignature.verify(
                                                    SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                                                    "huaweidb-server",
                                                    NOW,
                                                    body,
                                                    signature))
                                    .isTrue();
                        })
                .andRespond(
                        withSuccess(
                                objectMapper.writeValueAsBytes(result()),
                                MediaType.APPLICATION_JSON));

        ApprovedQueryResult result =
                gateway.execute(compiledQuery(), approvedSql(), subject(), requestContext());

        ExecuteApprovedQuery request =
                objectMapper.readValue(sentBody.get(), ExecuteApprovedQuery.class);
        assertThat(request.issuedAt()).isEqualTo(NOW);
        assertThat(request.expiresAt()).isEqualTo(NOW.plusSeconds(45));
        assertThat(request.astHash()).isEqualTo(APPROVED_AST_HASH);
        assertThat(result.requestId()).isEqualTo("request-1");
        assertThat(auditRecords).hasSize(1);
        assertThat(auditRecords.getFirst().attributes())
                .contains(
                        new com.huaweidb.contracts.v1.AuditEvent.AuditAttribute(
                                "ast_hash", APPROVED_AST_HASH));
        server.verify();
    }

    @Test
    void mapsProxyStatusWithoutExposingResponseBody() {
        server.expect(requestTo("http://127.0.0.1:8081/internal/v1/queries/execute"))
                .andRespond(
                        withStatus(HttpStatus.GATEWAY_TIMEOUT)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body("SELECT secret FROM credentials"));

        assertThatThrownBy(
                        () ->
                                gateway.execute(
                                        compiledQuery(),
                                        approvedSql(),
                                        subject(),
                                        requestContext()))
                .isInstanceOf(QueryExecutionException.class)
                .satisfies(
                        thrown -> {
                            QueryExecutionException exception = (QueryExecutionException) thrown;
                            assertThat(exception.errorCode()).isEqualTo(ErrorCode.QUERY_TIMEOUT);
                            assertThat(exception.getMessage())
                                    .isEqualTo("QUERY_TIMEOUT")
                                    .doesNotContain("SELECT", "secret", "credentials");
                        });
        assertThat(auditRecords.getFirst().attributes())
                .contains(
                        new com.huaweidb.contracts.v1.AuditEvent.AuditAttribute(
                                "ast_hash", APPROVED_AST_HASH),
                        new com.huaweidb.contracts.v1.AuditEvent.AuditAttribute(
                                "execution_outcome", "PROXY_REJECTED"));
        server.verify();
    }

    @Test
    void preservesControlledCostLimitErrorFromProxy() {
        server.expect(requestTo("http://127.0.0.1:8081/internal/v1/queries/execute"))
                .andRespond(
                        withStatus(HttpStatus.TOO_MANY_REQUESTS)
                                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                                .body("{\"error_code\":\"QUERY_COST_LIMIT_EXCEEDED\"}"));

        assertThatThrownBy(
                        () ->
                                gateway.execute(
                                        compiledQuery(),
                                        approvedSql(),
                                        subject(),
                                        requestContext()))
                .isInstanceOf(QueryExecutionException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_COST_LIMIT_EXCEEDED);
        server.verify();
    }

    @Test
    void allowsTheProxyToReturnItsControlledTimeoutResponse() {
        assertThat(HttpQueryExecutionGateway.transportReadTimeout(Duration.ofSeconds(2)))
                .isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    void signsCancellationAndBindsItToTheExecutingRequest() throws Exception {
        AtomicReference<byte[]> sentBody = new AtomicReference<>();
        server.expect(requestTo("http://127.0.0.1:8081/internal/v1/queries/cancel"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-HuaweiDB-Service-Identity", "huaweidb-server"))
                .andExpect(header("X-HuaweiDB-Timestamp", NOW.toString()))
                .andExpect(
                        request -> {
                            byte[] body = readBody(request.getBody());
                            sentBody.set(body);
                            assertThat(
                                            ServiceRequestSignature.verify(
                                                    SIGNING_KEY.getBytes(StandardCharsets.UTF_8),
                                                    "huaweidb-server",
                                                    NOW,
                                                    body,
                                                    request.getHeaders()
                                                            .getFirst("X-HuaweiDB-Signature")))
                                    .isTrue();
                        })
                .andRespond(withSuccess());

        gateway.cancel("query-1", "request-1", requestContext());

        QueryCancellationRequest request =
                objectMapper.readValue(sentBody.get(), QueryCancellationRequest.class);
        assertThat(request.queryId()).isEqualTo("query-1");
        assertThat(request.targetRequestId()).isEqualTo("request-1");
        assertThat(request.requestId()).startsWith("cancel-");
        assertThat(request.expiresAt()).isEqualTo(NOW.plusSeconds(45));
        server.verify();
    }

    private static byte[] readBody(java.io.OutputStream body) throws IOException {
        return ((java.io.ByteArrayOutputStream) body).toByteArray();
    }

    private static HuaweiDbProperties properties() {
        SecretValue password = new SecretValue("test-only-Password-7mQ2xR9v");
        return new HuaweiDbProperties(
                HuaweiDbProperties.RuntimeEnvironment.TEST,
                new HuaweiDbProperties.DatabaseSettings(
                        "jdbc:h2:mem:metadata", "metadata", password, Duration.ofSeconds(5)),
                new HuaweiDbProperties.DatabaseSettings(
                        "jdbc:h2:mem:audit", "audit", password, Duration.ofSeconds(5)),
                new HuaweiDbProperties.RedisSettings(
                        "redis://127.0.0.1:6379/15", password, Duration.ofSeconds(2)),
                new HuaweiDbProperties.LlmSettings(
                        "https://model.test.invalid/v1",
                        password,
                        "test-model",
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(30)),
                new HuaweiDbProperties.SecuritySettings(
                        new SecretValue("test-only-Jwt-4nR8xP2vM7kQ9sT6Aa"),
                        new SecretValue(SIGNING_KEY),
                        "issuer",
                        "audience",
                        Duration.ofMinutes(15),
                        Duration.ofDays(7),
                        Duration.ofSeconds(30)),
                new HuaweiDbProperties.IdentitySettings(true, password, password, password),
                new HuaweiDbProperties.PolicySettings(
                        "local-default", 1_000, Duration.ofMinutes(5)),
                new HuaweiDbProperties.QueryProxySettings(
                        "http://127.0.0.1:8081",
                        "huaweidb-server",
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(45)));
    }

    private static CompiledQuery compiledQuery() {
        return new CompiledQuery(
                "query-1",
                "retail",
                "retail-v1",
                "1.0.0",
                "local-v3",
                "a".repeat(64),
                "c".repeat(64),
                "SELECT 1",
                List.of(),
                List.of("analytics.orders"),
                List.of("analytics.orders.amount"),
                List.of("SUM"),
                100,
                10);
    }

    private static ApprovedSql approvedSql() {
        return new ApprovedSql(
                "SELECT /*+ HDB_REQUEST_ID('request-1') */ 1 LIMIT 10",
                APPROVED_AST_HASH,
                List.of(),
                List.of("analytics.orders"),
                List.of("analytics.orders.amount"),
                List.of("SUM"),
                List.of(),
                List.of("MAX_ROWS", "REQUEST_TAG"),
                10,
                100);
    }

    private static SubjectContext subject() {
        return new SubjectContext(
                ContractVersions.V1,
                "subject-1",
                SubjectContext.SubjectType.USER,
                "organization-1",
                List.of("ANALYST"),
                List.of(),
                1L);
    }

    private static RequestContext requestContext() {
        return new RequestContext(
                ContractVersions.V1,
                "request-1",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.INTERNAL_SERVICE,
                "zh-CN",
                NOW,
                null);
    }

    private static ApprovedQueryResult result() {
        QueryResult queryResult =
                new QueryResult(
                        ContractVersions.V1,
                        "query-1",
                        NOW,
                        QueryResult.Presentation.TABLE,
                        null,
                        List.of(),
                        List.of());
        return new ApprovedQueryResult(
                ContractVersions.V1,
                "request-1",
                "query-1",
                NOW,
                queryResult,
                new ApprovedQueryResult.ExecutionSummary("test-mysql", 0, 1, null, false),
                false);
    }
}
