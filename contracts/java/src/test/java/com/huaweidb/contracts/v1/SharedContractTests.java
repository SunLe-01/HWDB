package com.huaweidb.contracts.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class SharedContractTests {

    private static final Path CONTRACT_ROOT = Path.of("../jsonschema").normalize();
    private static final Path OPENAPI_FILE = Path.of("../openapi/huaweidb-api.v1.yaml").normalize();
    private static final Path INTERNAL_OPENAPI_FILE =
            Path.of("../openapi/huaweidb-query-proxy-internal.v1.yaml").normalize();
    private static final Path COMPATIBILITY_FILE =
            Path.of("../compatibility/v1-baseline.json").normalize();
    private static final Map<String, Class<?>> JAVA_CONTRACTS =
            Map.ofEntries(
                    Map.entry("audit-event.v1.schema.json", AuditEvent.class),
                    Map.entry("audit-event-page.v1.schema.json", AuditEventPage.class),
                    Map.entry("approved-query-result.v1.schema.json", ApprovedQueryResult.class),
                    Map.entry("clarification-request.v1.schema.json", ClarificationRequest.class),
                    Map.entry(
                            "enterprise-identity-revocation-request.v1.schema.json",
                            EnterpriseIdentityRevocationRequest.class),
                    Map.entry("execute-approved-query.v1.schema.json", ExecuteApprovedQuery.class),
                    Map.entry(
                            "development-session-request.v1.schema.json",
                            DevelopmentSessionRequest.class),
                    Map.entry("logout-request.v1.schema.json", LogoutRequest.class),
                    Map.entry(
                            "natural-language-query-request.v1.schema.json",
                            NaturalLanguageQueryRequest.class),
                    Map.entry(
                            "policy-evaluation-request.v1.schema.json",
                            PolicyEvaluationRequest.class),
                    Map.entry("policy-decision.v1.schema.json", PolicyDecision.class),
                    Map.entry(
                            "physical-schema-snapshot.v1.schema.json",
                            PhysicalSchemaSnapshot.class),
                    Map.entry(
                            "query-cancellation-request.v1.schema.json",
                            QueryCancellationRequest.class),
                    Map.entry(
                            "query-clarification-answer.v1.schema.json",
                            QueryClarificationAnswer.class),
                    Map.entry("query-ir.v1.schema.json", QueryIr.class),
                    Map.entry(
                            "query-ir-generation-result.v1.schema.json",
                            QueryIrGenerationResult.class),
                    Map.entry("query-result.v1.schema.json", QueryResult.class),
                    Map.entry("query-session.v1.schema.json", QuerySession.class),
                    Map.entry("query-session-list.v1.schema.json", QuerySessionList.class),
                    Map.entry("query-stream-event.v1.schema.json", QueryStreamEvent.class),
                    Map.entry(
                            "query-submission-request.v1.schema.json",
                            QuerySubmissionRequest.class),
                    Map.entry(
                            "query-validation-result.v1.schema.json", QueryValidationResult.class),
                    Map.entry("refresh-token-request.v1.schema.json", RefreshTokenRequest.class),
                    Map.entry("request-context.v1.schema.json", RequestContext.class),
                    Map.entry(
                            "schema-inspection-request.v1.schema.json",
                            SchemaInspectionRequest.class),
                    Map.entry(
                            "schema-synchronization-response.v1.schema.json",
                            SchemaSynchronizationResponse.class),
                    Map.entry("semantic-catalog.v1.schema.json", SemanticCatalog.class),
                    Map.entry("status-response.v1.schema.json", StatusResponse.class),
                    Map.entry("subject-context.v1.schema.json", SubjectContext.class),
                    Map.entry("token-response.v1.schema.json", TokenResponse.class));

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void keepsPublishedV1SchemasBackwardCompatible() throws IOException {
        JsonNode baseline = objectMapper.readTree(COMPATIBILITY_FILE.toFile());
        JsonNode contracts = baseline.path("contracts");
        List<Path> schemas = schemaFiles();

        assertThat(baseline.path("contract_version").asText()).isEqualTo(ContractVersions.V1);
        assertThat(contracts.size()).isEqualTo(schemas.size());
        for (Path schemaFile : schemas) {
            JsonNode schema = objectMapper.readTree(schemaFile.toFile());
            JsonNode published = contracts.path(schemaFile.getFileName().toString());
            assertThat(published.isMissingNode()).isFalse();
            assertThat(schema.path("$schema").asText())
                    .isEqualTo("https://json-schema.org/draft/2020-12/schema");
            assertThat(schema.path("$id").asText()).contains("/v1/");
            assertThat(schema.path("type").asText()).isEqualTo("object");
            assertThat(schema.path("additionalProperties").asBoolean()).isFalse();
            assertThat(schema.path("properties").path("contract_version").path("const").asText())
                    .isEqualTo(ContractVersions.V1);

            Set<String> publishedProperties = textSet(published.path("properties"));
            assertThat(schema.path("properties").propertyNames()).containsAll(publishedProperties);
            assertThat(textSet(schema.path("required")))
                    .containsExactlyInAnyOrderElementsOf(textSet(published.path("required")));
            for (Map.Entry<String, JsonNode> entry : published.path("enums").properties()) {
                assertThat(textSet(schema.path("properties").path(entry.getKey()).path("enum")))
                        .containsAll(textSet(entry.getValue()));
            }
        }
    }

    @Test
    void keepsJavaRecordJsonNamesAlignedWithSchemas() throws IOException {
        for (Map.Entry<String, Class<?>> entry : JAVA_CONTRACTS.entrySet()) {
            JsonNode schema = objectMapper.readTree(CONTRACT_ROOT.resolve(entry.getKey()).toFile());
            assertThat(jsonPropertyNames(entry.getValue()))
                    .containsExactlyInAnyOrderElementsOf(schema.path("properties").propertyNames());
        }

        JsonNode problem =
                objectMapper.readTree(
                        CONTRACT_ROOT.resolve("problem-detail.v1.schema.json").toFile());
        assertThat(textSet(problem.path("properties").path("error_code").path("enum")))
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(ErrorCode.values()).map(Enum::name).toList());
        assertThat(Arrays.stream(ErrorCode.values()).map(ErrorCode::title))
                .allSatisfy(title -> assertThat(title).isNotBlank());
    }

    @Test
    void openApiReferencesOnlyPublishedSchemas() throws IOException {
        Map<Path, String> documents =
                Map.of(
                        OPENAPI_FILE,
                        "/api/v1/status",
                        INTERNAL_OPENAPI_FILE,
                        "/internal/v1/queries/execute");
        for (Map.Entry<Path, String> document : documents.entrySet()) {
            Map<?, ?> openApi;
            try (var reader = Files.newBufferedReader(document.getKey())) {
                openApi = new Yaml().load(reader);
            }
            assertThat(openApi.get("openapi")).isEqualTo("3.1.0");
            assertThat(map(openApi.get("paths")).containsKey(document.getValue())).isTrue();

            List<String> references = new ArrayList<>();
            collectReferences(openApi, references);
            assertThat(references).isNotEmpty();
            for (String reference : references) {
                if (reference.startsWith("../jsonschema/")) {
                    assertThat(document.getKey().getParent().resolve(reference).normalize())
                            .exists();
                } else {
                    assertThat(reference).startsWith("#/components/");
                }
            }
        }
    }

    @Test
    void contractCollectionsAreImmutableSnapshots() {
        List<String> roles = new ArrayList<>(List.of("ANALYST"));
        SubjectContext subject =
                new SubjectContext(
                        ContractVersions.V1,
                        "subject-1",
                        SubjectContext.SubjectType.USER,
                        "org-1",
                        roles,
                        List.of(new SubjectContext.SubjectAttribute("region", "east")));
        roles.add("ADMIN");
        assertThat(subject.roles()).containsExactly("ANALYST");
        assertThatThrownBy(() -> subject.roles().add("ADMIN"))
                .isInstanceOf(UnsupportedOperationException.class);

        QueryIr.QueryFilter filter =
                new QueryIr.QueryFilter(
                        "region", QueryIr.FilterOperator.EQ, new ArrayList<>(List.of("east")));
        QueryIr queryIr =
                new QueryIr(
                        ContractVersions.V1,
                        ContractVersions.V1,
                        "query-1",
                        "semantic-1",
                        List.of("sales"),
                        List.of("region"),
                        List.of(filter),
                        100);
        PolicyDecision decision =
                new PolicyDecision(
                        ContractVersions.V1,
                        "decision-1",
                        PolicyDecision.Effect.ALLOW,
                        subject.subjectId(),
                        "policy-1",
                        List.of("ROLE_ALLOWED"),
                        List.of(
                                new PolicyDecision.PolicyObligation(
                                        PolicyDecision.ObligationType.MAX_ROWS,
                                        queryIr.queryId(),
                                        "100")));
        QueryResult result =
                new QueryResult(
                        ContractVersions.V1,
                        queryIr.queryId(),
                        Instant.EPOCH,
                        QueryResult.Presentation.TABLE,
                        null,
                        List.of(
                                new QueryResult.ResultColumn(
                                        "sales", "Sales", QueryResult.DataType.DECIMAL, false)),
                        List.of(
                                new QueryResult.ResultRow(
                                        List.of(new QueryResult.ResultCell("sales", "42.00")))));
        AuditEvent audit =
                new AuditEvent(
                        ContractVersions.V1,
                        "event-1",
                        "request-1",
                        "0123456789abcdef0123456789abcdef",
                        Instant.EPOCH,
                        AuditEvent.EventType.QUERY_EXECUTION,
                        subject.subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "query",
                        queryIr.queryId(),
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "decision_id", decision.decisionId())));

        assertThat(result.rows()).hasSize(1);
        assertThat(audit.attributes()).hasSize(1);
        assertThat(filter.values()).containsExactly("east");
    }

    @Test
    void queryOrchestrationContractsAreTypedImmutableSnapshots() {
        QuerySubmissionRequest submission =
                new QuerySubmissionRequest(
                        ContractVersions.V1,
                        "idem-query-001",
                        "conversation-1",
                        "retail-sales-v1",
                        "sales by region");
        List<QueryClarificationAnswer.Answer> answers =
                new ArrayList<>(
                        List.of(new QueryClarificationAnswer.Answer("clarify-time", "2026 Q1")));
        QueryClarificationAnswer clarification =
                new QueryClarificationAnswer(ContractVersions.V1, "idem-answer-001", answers);
        List<String> metricIds = new ArrayList<>(List.of("metric:sales"));
        QuerySession.ResultMetadata metadata =
                new QuerySession.ResultMetadata(
                        metricIds,
                        List.of("dimension:region"),
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 3, 31),
                        "local-v3",
                        List.of("customer.phone"),
                        true,
                        Instant.EPOCH);
        QuerySession.Failure failure =
                new QuerySession.Failure(ErrorCode.QUERY_TIMEOUT, "QUERY_TIMEOUT", true);
        QuerySession session =
                new QuerySession(
                        ContractVersions.V1,
                        "query-1",
                        submission.conversationId(),
                        submission.semanticModelVersion(),
                        submission.question(),
                        QuerySession.State.COMPLETED,
                        6,
                        Instant.EPOCH,
                        Instant.EPOCH,
                        null,
                        null,
                        metadata,
                        null);
        List<QuerySession> sessions = new ArrayList<>(List.of(session));
        QuerySessionList history = new QuerySessionList(ContractVersions.V1, sessions);
        QueryStreamEvent event =
                new QueryStreamEvent(
                        ContractVersions.V1,
                        session.queryId(),
                        session.sequence(),
                        QueryStreamEvent.EventType.TERMINAL,
                        session.state(),
                        Instant.EPOCH,
                        session);

        answers.clear();
        metricIds.clear();
        sessions.clear();
        assertThat(clarification.answers()).hasSize(1);
        assertThat(metadata.metricIds()).containsExactly("metric:sales");
        assertThat(history.sessions()).containsExactly(session);
        assertThat(event.snapshot()).isSameAs(session);
        assertThat(failure.retryable()).isTrue();
        assertThat(QuerySession.State.values()).contains(QuerySession.State.CLARIFICATION_REQUIRED);
        assertThat(QueryStreamEvent.EventType.values())
                .containsExactly(
                        QueryStreamEvent.EventType.STATE_CHANGED,
                        QueryStreamEvent.EventType.TERMINAL);
    }

    @Test
    void sensitiveAuthenticationContractsHaveRedactedStringRepresentations() {
        assertThat(new RefreshTokenRequest(ContractVersions.V1, "sensitive-refresh-token"))
                .asString()
                .doesNotContain("sensitive-refresh-token");
        assertThat(new LogoutRequest(ContractVersions.V1, "sensitive-logout-token"))
                .asString()
                .doesNotContain("sensitive-logout-token");
        assertThat(
                        new TokenResponse(
                                ContractVersions.V1,
                                TokenResponse.TokenType.Bearer,
                                "sensitive-access-token",
                                900,
                                "sensitive-refresh-token",
                                3600))
                .asString()
                .doesNotContain("sensitive-access-token", "sensitive-refresh-token");
    }

    @Test
    void policyConstraintContractsAreTypedImmutableSnapshots() {
        List<String> values = new ArrayList<>(List.of("EAST"));
        PolicyDecision.RowFilter rowFilter =
                new PolicyDecision.RowFilter(
                        "store.region_code", PolicyDecision.FilterOperator.IN, values);
        List<PolicyDecision.RowFilter> rowFilters = new ArrayList<>(List.of(rowFilter));
        PolicyDecision.DataConstraints constraints =
                new PolicyDecision.DataConstraints(
                        List.of("retail_sales"),
                        List.of("domain:retail_sales"),
                        rowFilters,
                        List.of(
                                new PolicyDecision.ColumnMask(
                                        "customer.phone", PolicyDecision.MaskType.REDACT)),
                        1000L,
                        100000L,
                        false,
                        false);

        values.add("SOUTH");
        rowFilters.clear();
        assertThat(rowFilter.values()).containsExactly("EAST");
        assertThat(constraints.rowFilters()).containsExactly(rowFilter);
        assertThatThrownBy(() -> constraints.rowFilters().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(Arrays.stream(PolicyDecision.MaskType.values()))
                .containsExactly(
                        PolicyDecision.MaskType.LAST4,
                        PolicyDecision.MaskType.HASH,
                        PolicyDecision.MaskType.REDACT);
        assertThat(Arrays.stream(PolicyDecision.FilterOperator.values()))
                .containsExactly(
                        PolicyDecision.FilterOperator.EQ, PolicyDecision.FilterOperator.IN);
    }

    @Test
    void semanticAndQueryValidationContractsAreTypedImmutableSnapshots() {
        QueryIr queryIr =
                new QueryIr(
                        ContractVersions.V1,
                        ContractVersions.V1,
                        "query-1",
                        "retail-sales-v1",
                        List.of("metric:sales_amount"),
                        List.of("dimension:order_date"),
                        List.of(),
                        100,
                        List.of("retail_sales"),
                        new QueryIr.TimeRange(
                                "dimension:order_date",
                                LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 1, 31),
                                "Asia/Shanghai",
                                QueryIr.TimeGranularity.MONTH),
                        new QueryIr.Comparison(QueryIr.ComparisonType.YEAR_OVER_YEAR, 1),
                        List.of(
                                new QueryIr.QuerySort(
                                        "metric:sales_amount", QueryIr.SortDirection.DESC)),
                        10,
                        new BigDecimal("0.95"),
                        QueryIr.ClarificationState.CONFIRMED,
                        List.of(
                                new QueryIr.Ambiguity(
                                        QueryIr.AmbiguityType.METRIC,
                                        List.of("metric:sales_amount", "metric:order_count"))));
        ClarificationRequest clarification =
                new ClarificationRequest(
                        ContractVersions.V1,
                        queryIr.queryId(),
                        List.of("METRIC_AMBIGUITY"),
                        List.of(
                                new ClarificationRequest.ClarificationQuestion(
                                        "clarify-1",
                                        ClarificationRequest.ClarificationType.METRIC_AMBIGUITY,
                                        List.of("metric:sales_amount", "metric:order_count"))));
        QueryValidationResult validation =
                new QueryValidationResult(
                        ContractVersions.V1,
                        QueryValidationResult.Status.CLARIFICATION_REQUIRED,
                        null,
                        null,
                        clarification,
                        clarification.reasonCodes(),
                        queryIr.semanticModelVersion(),
                        "local-v2");

        List<SemanticCatalog.Metric> mutableMetrics =
                new ArrayList<>(
                        List.of(
                                new SemanticCatalog.Metric(
                                        "metric:sales_amount",
                                        "retail_sales",
                                        "dataset:orders",
                                        "Sales",
                                        SemanticCatalog.DataType.DECIMAL,
                                        SemanticCatalog.MetricAggregation.SUM,
                                        "CNY",
                                        "dimension:order_date",
                                        List.of("dimension:order_date"),
                                        List.of("dataset:orders"),
                                        "sales-root",
                                        List.of(
                                                new SemanticCatalog.FormulaNode(
                                                        "sales-field",
                                                        SemanticCatalog.FormulaNodeType.FIELD,
                                                        "field:orders.grand_total",
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        null),
                                                new SemanticCatalog.FormulaNode(
                                                        "sales-root",
                                                        SemanticCatalog.FormulaNodeType.AGGREGATE,
                                                        null,
                                                        null,
                                                        null,
                                                        SemanticCatalog.AggregateFunction.SUM,
                                                        "sales-field",
                                                        null)),
                                        SemanticCatalog.Classification.INTERNAL)));
        SemanticCatalog catalog =
                new SemanticCatalog(
                        ContractVersions.V1,
                        "retail-sales-v1",
                        "1.0.0",
                        SemanticCatalog.PublicationStatus.PUBLISHED,
                        List.of(
                                new SemanticCatalog.Domain(
                                        "retail_sales",
                                        "Retail Sales",
                                        SemanticCatalog.Classification.INTERNAL,
                                        "owner")),
                        List.of(
                                new SemanticCatalog.Dataset(
                                        "dataset:orders",
                                        "retail_sales",
                                        SemanticCatalog.DatasetType.FACT,
                                        "mysql.retail.orders",
                                        SemanticCatalog.QualityStatus.VERIFIED,
                                        SemanticCatalog.RefreshStatus.CURRENT,
                                        SemanticCatalog.Classification.INTERNAL)),
                        mutableMetrics,
                        List.of(
                                new SemanticCatalog.Dimension(
                                        "dimension:order_date",
                                        "retail_sales",
                                        "dataset:orders",
                                        "field:orders.ordered_at",
                                        "Order Date",
                                        SemanticCatalog.DataType.TIMESTAMP,
                                        "enum:month",
                                        true,
                                        SemanticCatalog.Classification.INTERNAL)),
                        List.of(
                                new SemanticCatalog.EnumSetDefinition(
                                        "enum:month",
                                        List.of(new SemanticCatalog.EnumValue("JAN", "January")))),
                        List.of(
                                new SemanticCatalog.Term(
                                        "term:sales", "sales", "metric:sales_amount")),
                        List.of(
                                new SemanticCatalog.Join(
                                        "join:orders-regions",
                                        "dataset:orders",
                                        "field:orders.region_id",
                                        "dataset:regions",
                                        "field:regions.region_id",
                                        SemanticCatalog.JoinCardinality.MANY_TO_ONE)));
        mutableMetrics.clear();

        assertThat(validation.clarification()).isEqualTo(clarification);
        assertThat(catalog.metrics()).hasSize(1);
        assertThatThrownBy(() -> catalog.metrics().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(Arrays.stream(QueryIr.DataType.values())).hasSize(6);
        assertThat(Arrays.stream(QueryIr.TimeGranularity.values())).hasSize(5);
        assertThat(Arrays.stream(QueryIr.ComparisonType.values())).hasSize(2);
        assertThat(Arrays.stream(QueryIr.SortDirection.values())).hasSize(2);
        assertThat(Arrays.stream(QueryIr.ClarificationState.values())).hasSize(3);
        assertThat(Arrays.stream(QueryIr.AmbiguityType.values())).hasSize(3);
        assertThat(Arrays.stream(ClarificationRequest.ClarificationType.values())).hasSize(5);
        assertThat(Arrays.stream(QueryValidationResult.Status.values())).hasSize(3);
        assertThat(Arrays.stream(SemanticCatalog.PublicationStatus.values())).hasSize(3);
        assertThat(Arrays.stream(SemanticCatalog.Classification.values())).hasSize(4);
        assertThat(Arrays.stream(SemanticCatalog.QualityStatus.values())).hasSize(3);
        assertThat(Arrays.stream(SemanticCatalog.RefreshStatus.values())).hasSize(3);
        assertThat(Arrays.stream(SemanticCatalog.DatasetType.values())).hasSize(3);
        assertThat(Arrays.stream(SemanticCatalog.DataType.values())).hasSize(6);
        assertThat(Arrays.stream(SemanticCatalog.MetricAggregation.values())).hasSize(5);
        assertThat(Arrays.stream(SemanticCatalog.FormulaNodeType.values())).hasSize(8);
        assertThat(Arrays.stream(SemanticCatalog.AggregateFunction.values())).hasSize(4);
        assertThat(Arrays.stream(SemanticCatalog.JoinCardinality.values())).hasSize(5);
    }

    @Test
    void createsEveryNewBoundaryEnumAndRequestContract() {
        assertThat(Arrays.stream(DevelopmentSessionRequest.Role.values()))
                .allSatisfy(
                        role -> {
                            DevelopmentSessionRequest request =
                                    new DevelopmentSessionRequest(ContractVersions.V1, role);
                            assertThat(request.contractVersion()).isEqualTo(ContractVersions.V1);
                            assertThat(request.role()).isEqualTo(role);
                        });
        assertThat(Arrays.stream(PolicyEvaluationRequest.Action.values()))
                .allSatisfy(
                        action ->
                                assertThat(
                                                new PolicyEvaluationRequest(
                                                                ContractVersions.V1,
                                                                action,
                                                                "domain:retail_sales")
                                                        .action())
                                        .isEqualTo(action));
        assertThat(Arrays.stream(RequestContext.Caller.values()))
                .allSatisfy(
                        caller ->
                                assertThat(
                                                new RequestContext(
                                                                ContractVersions.V1,
                                                                "request-1",
                                                                "0123456789abcdef0123456789abcdef",
                                                                caller,
                                                                "zh-CN",
                                                                Instant.EPOCH,
                                                                null)
                                                        .caller())
                                        .isEqualTo(caller));
        assertThat(
                        new StatusResponse(
                                        ContractVersions.V1,
                                        "huaweidb-server",
                                        "ok",
                                        "0.1.0",
                                        "request-1")
                                .status())
                .isEqualTo("ok");
    }

    private List<Path> schemaFiles() throws IOException {
        try (var paths = Files.list(CONTRACT_ROOT)) {
            return paths.filter(path -> path.toString().endsWith(".v1.schema.json"))
                    .sorted()
                    .toList();
        }
    }

    private static Set<String> textSet(JsonNode array) {
        Set<String> values = new TreeSet<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static Set<String> jsonPropertyNames(Class<?> type) {
        Set<String> names = new TreeSet<>();
        for (RecordComponent component : type.getRecordComponents()) {
            JsonProperty property = component.getAnnotation(JsonProperty.class);
            if (property == null) {
                property = component.getAccessor().getAnnotation(JsonProperty.class);
            }
            names.add(property == null ? component.getName() : property.value());
        }
        return names;
    }

    private static void collectReferences(Object node, List<String> references) {
        if (node instanceof Map<?, ?> values) {
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                if ("$ref".equals(entry.getKey())) {
                    references.add(entry.getValue().toString());
                } else {
                    collectReferences(entry.getValue(), references);
                }
            }
        } else if (node instanceof List<?> values) {
            values.forEach(value -> collectReferences(value, references));
        }
    }

    private static Map<?, ?> map(Object value) {
        if (value instanceof Map<?, ?> mapping) {
            return mapping;
        }
        throw new IllegalArgumentException("Expected a mapping in the OpenAPI document");
    }
}
