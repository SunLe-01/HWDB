package com.huaweidb.contracts.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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
    private static final Path COMPATIBILITY_FILE =
            Path.of("../compatibility/v1-baseline.json").normalize();
    private static final Map<String, Class<?>> JAVA_CONTRACTS =
            Map.of(
                    "audit-event.v1.schema.json", AuditEvent.class,
                    "policy-decision.v1.schema.json", PolicyDecision.class,
                    "query-ir.v1.schema.json", QueryIr.class,
                    "query-result.v1.schema.json", QueryResult.class,
                    "request-context.v1.schema.json", RequestContext.class,
                    "status-response.v1.schema.json", StatusResponse.class,
                    "subject-context.v1.schema.json", SubjectContext.class);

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
        Map<?, ?> openApi;
        try (var reader = Files.newBufferedReader(OPENAPI_FILE)) {
            openApi = new Yaml().load(reader);
        }
        assertThat(openApi.get("openapi")).isEqualTo("3.1.0");
        assertThat(map(openApi.get("paths")).containsKey("/api/v1/status")).isTrue();

        List<String> references = new ArrayList<>();
        collectReferences(openApi, references);
        assertThat(references).isNotEmpty();
        for (String reference : references) {
            if (reference.startsWith("../jsonschema/")) {
                assertThat(OPENAPI_FILE.getParent().resolve(reference).normalize()).exists();
            } else {
                assertThat(reference).startsWith("#/components/");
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
