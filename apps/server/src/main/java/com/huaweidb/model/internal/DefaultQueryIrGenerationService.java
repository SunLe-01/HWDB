package com.huaweidb.model.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.ModelGatewayProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ClarificationRequest;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.model.ModelGateway;
import com.huaweidb.model.ModelGatewayException;
import com.huaweidb.model.ModelGatewayRequest;
import com.huaweidb.model.ModelGatewayResult;
import com.huaweidb.model.QueryIrGenerationService;
import com.huaweidb.queryir.QueryIrValidator;
import com.huaweidb.schema.AuthorizedSchemaContext;
import com.huaweidb.schema.AuthorizedSchemaContext.DeniedAssetType;
import com.huaweidb.schema.AuthorizedSchemaRetriever;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class DefaultQueryIrGenerationService implements QueryIrGenerationService {

    private static final String OPENAI_COMPATIBLE_PROVIDER = "openai-compatible";

    private final AuthorizedSchemaRetriever schemaRetriever;
    private final ModelGateway modelGateway;
    private final QueryIrValidator queryIrValidator;
    private final AuditRecorder auditRecorder;
    private final HuaweiDbProperties.LlmSettings llm;
    private final ModelGatewayProperties properties;
    private final Clock clock;

    @Autowired
    DefaultQueryIrGenerationService(
            AuthorizedSchemaRetriever schemaRetriever,
            ModelGateway modelGateway,
            QueryIrValidator queryIrValidator,
            AuditRecorder auditRecorder,
            HuaweiDbProperties huaweidbProperties,
            ModelGatewayProperties properties) {
        this(
                schemaRetriever,
                modelGateway,
                queryIrValidator,
                auditRecorder,
                huaweidbProperties.llm(),
                properties,
                Clock.systemUTC());
    }

    DefaultQueryIrGenerationService(
            AuthorizedSchemaRetriever schemaRetriever,
            ModelGateway modelGateway,
            QueryIrValidator queryIrValidator,
            AuditRecorder auditRecorder,
            HuaweiDbProperties.LlmSettings llm,
            ModelGatewayProperties properties,
            Clock clock) {
        this.schemaRetriever = schemaRetriever;
        this.modelGateway = modelGateway;
        this.queryIrValidator = queryIrValidator;
        this.auditRecorder = auditRecorder;
        this.llm = llm;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public QueryIrGenerationResult generate(
            NaturalLanguageQueryRequest request,
            SubjectContext subject,
            RequestContext requestContext) {
        long retrievalStarted = System.nanoTime();
        AuthorizedSchemaContext schema =
                schemaRetriever.retrieve(
                        request.question(),
                        request.semanticModelVersion(),
                        subject,
                        requestContext);
        auditRetrieval(request, subject, schema, elapsedMillis(retrievalStarted));
        long modelStarted = System.nanoTime();
        if (!schema.deniedAssetTypes().isEmpty()) {
            QueryIrGenerationResult result = unauthorizedContext(request, schema);
            audit(
                    request,
                    subject,
                    schema,
                    result.validation().status(),
                    result.usage(),
                    "none",
                    llm.model(),
                    elapsedMillis(modelStarted));
            return result;
        }
        if (schema.chunks().isEmpty()) {
            QueryIrGenerationResult result = unavailableContext(request, schema);
            audit(
                    request,
                    subject,
                    schema,
                    result.validation().status(),
                    result.usage(),
                    "none",
                    llm.model(),
                    elapsedMillis(modelStarted));
            return result;
        }
        try {
            ModelGatewayResult generated =
                    modelGateway.generate(
                            new ModelGatewayRequest(
                                    request.queryId(),
                                    request.question(),
                                    request.semanticModelVersion(),
                                    requestContext.locale(),
                                    schema));
            var groundedCandidate =
                    DeterministicQueryIrGrounder.ground(generated.candidate(), schema);
            QueryValidationResult validation =
                    queryIrValidator.validate(groundedCandidate, subject, requestContext);
            QueryIrGenerationResult result =
                    new QueryIrGenerationResult(
                            ContractVersions.V1,
                            request.queryId(),
                            generated.provider(),
                            generated.model(),
                            generated.promptVersion(),
                            schema.retrievalVersion(),
                            Instant.now(clock),
                            validation,
                            generated.usage());
            audit(
                    request,
                    subject,
                    schema,
                    validation.status(),
                    generated.usage(),
                    generated.provider(),
                    generated.model(),
                    elapsedMillis(modelStarted));
            return result;
        } catch (ModelGatewayException exception) {
            audit(
                    request,
                    subject,
                    schema,
                    QueryValidationResult.Status.REJECTED,
                    new QueryIrGenerationResult.ModelUsage(0, 0, 0),
                    OPENAI_COMPATIBLE_PROVIDER,
                    llm.model(),
                    elapsedMillis(modelStarted));
            throw exception;
        }
    }

    private QueryIrGenerationResult unavailableContext(
            NaturalLanguageQueryRequest request, AuthorizedSchemaContext schema) {
        String reason = "SCHEMA_CONTEXT_UNAVAILABLE";
        ClarificationRequest clarification =
                new ClarificationRequest(
                        ContractVersions.V1,
                        request.queryId(),
                        List.of(reason),
                        List.of(
                                new ClarificationRequest.ClarificationQuestion(
                                        "clarify-"
                                                + sha256(request.queryId() + "|" + reason)
                                                        .substring(0, 24),
                                        ClarificationRequest.ClarificationType
                                                .SCHEMA_CONTEXT_UNAVAILABLE,
                                        List.of())));
        QueryValidationResult validation =
                new QueryValidationResult(
                        ContractVersions.V1,
                        QueryValidationResult.Status.CLARIFICATION_REQUIRED,
                        null,
                        null,
                        clarification,
                        List.of(reason),
                        request.semanticModelVersion(),
                        schema.policyVersion());
        return new QueryIrGenerationResult(
                ContractVersions.V1,
                request.queryId(),
                "none",
                llm.model(),
                properties.promptVersion(),
                schema.retrievalVersion(),
                Instant.now(clock),
                validation,
                new QueryIrGenerationResult.ModelUsage(0, 0, 0));
    }

    private QueryIrGenerationResult unauthorizedContext(
            NaturalLanguageQueryRequest request, AuthorizedSchemaContext schema) {
        List<String> reasonCodes =
                schema.deniedAssetTypes().stream()
                        .map(DefaultQueryIrGenerationService::authorizationReasonCode)
                        .toList();
        QueryValidationResult validation =
                new QueryValidationResult(
                        ContractVersions.V1,
                        QueryValidationResult.Status.REJECTED,
                        null,
                        null,
                        null,
                        reasonCodes,
                        request.semanticModelVersion(),
                        schema.policyVersion());
        return new QueryIrGenerationResult(
                ContractVersions.V1,
                request.queryId(),
                "none",
                llm.model(),
                properties.promptVersion(),
                schema.retrievalVersion(),
                Instant.now(clock),
                validation,
                new QueryIrGenerationResult.ModelUsage(0, 0, 0));
    }

    private static String authorizationReasonCode(DeniedAssetType type) {
        return switch (type) {
            case METRIC -> "METRIC_NOT_AUTHORIZED";
            case DIMENSION -> "DIMENSION_NOT_AUTHORIZED";
        };
    }

    private void audit(
            NaturalLanguageQueryRequest request,
            SubjectContext subject,
            AuthorizedSchemaContext schema,
            QueryValidationResult.Status status,
            QueryIrGenerationResult.ModelUsage usage,
            String provider,
            String model,
            long durationMs) {
        List<AuditEvent.AuditAttribute> attributes = new ArrayList<>();
        attributes.add(new AuditEvent.AuditAttribute("question_hash", sha256(request.question())));
        attributes.add(new AuditEvent.AuditAttribute("semantic_version", schema.semanticVersion()));
        attributes.add(new AuditEvent.AuditAttribute("policy_version", schema.policyVersion()));
        attributes.add(
                new AuditEvent.AuditAttribute("retrieval_version", schema.retrievalVersion()));
        attributes.add(
                new AuditEvent.AuditAttribute(
                        "retrieved_chunk_count", Integer.toString(schema.chunks().size())));
        attributes.add(new AuditEvent.AuditAttribute("provider", bounded(provider, 128)));
        attributes.add(new AuditEvent.AuditAttribute("model", bounded(model, 128)));
        attributes.add(new AuditEvent.AuditAttribute("prompt_version", properties.promptVersion()));
        attributes.add(new AuditEvent.AuditAttribute("generation_outcome", status.name()));
        attributes.add(
                new AuditEvent.AuditAttribute("input_tokens", Long.toString(usage.inputTokens())));
        attributes.add(
                new AuditEvent.AuditAttribute(
                        "output_tokens", Long.toString(usage.outputTokens())));
        attributes.add(new AuditEvent.AuditAttribute("duration_ms", Long.toString(durationMs)));
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.MODEL_INVOCATION,
                        subject.subjectId(),
                        status == QueryValidationResult.Status.VALID
                                ? AuditEvent.Outcome.SUCCESS
                                : AuditEvent.Outcome.FAILED,
                        "model_generation",
                        request.queryId(),
                        attributes));
    }

    private void auditRetrieval(
            NaturalLanguageQueryRequest request,
            SubjectContext subject,
            AuthorizedSchemaContext schema,
            long durationMs) {
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.SCHEMA_RETRIEVAL,
                        subject.subjectId(),
                        schema.chunks().isEmpty()
                                ? AuditEvent.Outcome.FAILED
                                : AuditEvent.Outcome.SUCCESS,
                        "authorized_schema",
                        request.queryId(),
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "semantic_version", schema.semanticVersion()),
                                new AuditEvent.AuditAttribute(
                                        "policy_version", schema.policyVersion()),
                                new AuditEvent.AuditAttribute(
                                        "retrieval_version", schema.retrievalVersion()),
                                new AuditEvent.AuditAttribute(
                                        "retrieved_chunk_count",
                                        Integer.toString(schema.chunks().size())),
                                new AuditEvent.AuditAttribute(
                                        "duration_ms", Long.toString(durationMs)))));
    }

    private static long elapsedMillis(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private static String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
