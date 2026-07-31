package com.huaweidb.model.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.ModelGatewayProperties;
import com.huaweidb.config.security.SecretValue;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.model.ModelGateway;
import com.huaweidb.queryir.QueryIrValidator;
import com.huaweidb.schema.AuthorizedSchemaContext;
import com.huaweidb.schema.AuthorizedSchemaContext.DeniedAssetType;
import com.huaweidb.schema.AuthorizedSchemaRetriever;
import com.huaweidb.schema.internal.SchemaTestFixtures;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DefaultQueryIrGenerationServiceTests {

    @Test
    void rejectsExactUnauthorizedSemanticMatchWithoutCallingModel() {
        AuthorizedSchemaRetriever retriever = mock(AuthorizedSchemaRetriever.class);
        ModelGateway gateway = mock(ModelGateway.class);
        QueryIrValidator validator = mock(QueryIrValidator.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        NaturalLanguageQueryRequest request =
                new NaturalLanguageQueryRequest(
                        ContractVersions.V1, "query-1", "retail-v1", "restricted metric");
        AuthorizedSchemaContext denied =
                new AuthorizedSchemaContext(
                        "retail-v1",
                        "1.2.0",
                        "policy-v1",
                        "a".repeat(64),
                        1_000,
                        List.of(DeniedAssetType.METRIC),
                        List.of());
        when(retriever.retrieve(
                        request.question(),
                        request.semanticModelVersion(),
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext()))
                .thenReturn(denied);
        DefaultQueryIrGenerationService service =
                service(retriever, gateway, validator, auditRecorder);

        var result =
                service.generate(
                        request, SchemaTestFixtures.admin(), SchemaTestFixtures.requestContext());

        assertThat(result.provider()).isEqualTo("none");
        assertThat(result.validation().status()).isEqualTo(QueryValidationResult.Status.REJECTED);
        assertThat(result.validation().reasonCodes()).containsExactly("METRIC_NOT_AUTHORIZED");
        assertThat(result.usage().totalTokens()).isZero();
        verifyNoInteractions(gateway, validator);
    }

    @Test
    void returnsControlledClarificationWithoutCallingModelWhenRecallIsEmpty() {
        AuthorizedSchemaRetriever retriever = mock(AuthorizedSchemaRetriever.class);
        ModelGateway gateway = mock(ModelGateway.class);
        QueryIrValidator validator = mock(QueryIrValidator.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        NaturalLanguageQueryRequest request =
                new NaturalLanguageQueryRequest(
                        ContractVersions.V1, "query-1", "retail-v1", "unknown measure");
        AuthorizedSchemaContext empty =
                new AuthorizedSchemaContext(
                        "retail-v1",
                        "1.2.0",
                        "policy-v1",
                        "a".repeat(64),
                        1_000,
                        List.of(),
                        List.of());
        when(retriever.retrieve(
                        request.question(),
                        request.semanticModelVersion(),
                        SchemaTestFixtures.admin(),
                        SchemaTestFixtures.requestContext()))
                .thenReturn(empty);
        DefaultQueryIrGenerationService service =
                service(retriever, gateway, validator, auditRecorder);

        var result =
                service.generate(
                        request, SchemaTestFixtures.admin(), SchemaTestFixtures.requestContext());

        assertThat(result.validation().status())
                .isEqualTo(QueryValidationResult.Status.CLARIFICATION_REQUIRED);
        assertThat(result.validation().reasonCodes()).containsExactly("SCHEMA_CONTEXT_UNAVAILABLE");
        assertThat(result.usage().totalTokens()).isZero();
        verifyNoInteractions(gateway, validator);
        ArgumentCaptor<AuditRecord> audit = ArgumentCaptor.forClass(AuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(audit.capture());
        assertThat(audit.getAllValues())
                .extracting(AuditRecord::eventType)
                .containsExactlyInAnyOrder(
                        AuditEvent.EventType.SCHEMA_RETRIEVAL,
                        AuditEvent.EventType.MODEL_INVOCATION);
        AuditRecord modelAudit =
                audit.getAllValues().stream()
                        .filter(value -> value.eventType() == AuditEvent.EventType.MODEL_INVOCATION)
                        .findFirst()
                        .orElseThrow();
        assertThat(modelAudit.attributes())
                .anySatisfy(
                        attribute -> {
                            assertThat(attribute.name()).isEqualTo("provider");
                            assertThat(attribute.value()).isEqualTo("none");
                        });
        assertThat(audit.getAllValues().toString()).doesNotContain(request.question());
    }

    private static DefaultQueryIrGenerationService service(
            AuthorizedSchemaRetriever retriever,
            ModelGateway gateway,
            QueryIrValidator validator,
            AuditRecorder auditRecorder) {
        HuaweiDbProperties.LlmSettings llm =
                new HuaweiDbProperties.LlmSettings(
                        "https://model.test.invalid/v1",
                        new SecretValue("test-only-LlmKey-8wR2mN7q"),
                        "test-model",
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5));
        ModelGatewayProperties properties =
                new ModelGatewayProperties(
                        "query-ir-v1",
                        ModelGatewayProperties.StructuredOutputMode.JSON_SCHEMA,
                        2,
                        Duration.ofSeconds(1),
                        1024,
                        0,
                        BigDecimal.ZERO);
        return new DefaultQueryIrGenerationService(
                retriever,
                gateway,
                validator,
                auditRecorder,
                llm,
                properties,
                Clock.fixed(Instant.parse("2026-07-28T12:00:00Z"), ZoneOffset.UTC));
    }
}
