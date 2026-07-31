package com.huaweidb.queryir.internal;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ClarificationRequest;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.queryir.QueryIrValidator;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.JoinGraph;
import com.huaweidb.semantic.SemanticCatalogService;
import com.huaweidb.semantic.SemanticCatalogUnavailableException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
class DeterministicQueryIrValidator implements QueryIrValidator {

    private static final String ASSET_UNAVAILABLE = "ASSET_UNAVAILABLE";

    private final SemanticCatalogService semanticCatalogService;
    private final Validator validator;
    private final ObjectMapper objectMapper;
    private final AuditRecorder auditRecorder;

    DeterministicQueryIrValidator(
            SemanticCatalogService semanticCatalogService,
            Validator validator,
            ObjectMapper objectMapper,
            AuditRecorder auditRecorder) {
        this.semanticCatalogService = semanticCatalogService;
        this.validator = validator;
        this.objectMapper = objectMapper;
        this.auditRecorder = auditRecorder;
    }

    @Override
    public QueryValidationResult validate(
            QueryIr candidate, SubjectContext subject, RequestContext requestContext) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(requestContext, "requestContext");
        String candidateHash = hash(candidate);
        if (!structurallyValid(candidate)) {
            return outcome(
                    candidate,
                    subject,
                    QueryValidationResult.Status.REJECTED,
                    null,
                    null,
                    null,
                    List.of("IR_STRUCTURE_INVALID"),
                    null,
                    candidateHash);
        }

        AuthorizedSemanticCatalog authorized;
        try {
            authorized =
                    semanticCatalogService.loadAuthorizedCatalog(
                            candidate.semanticModelVersion(), subject, requestContext);
        } catch (SemanticCatalogUnavailableException ignored) {
            return outcome(
                    candidate,
                    subject,
                    QueryValidationResult.Status.REJECTED,
                    null,
                    null,
                    null,
                    List.of(ASSET_UNAVAILABLE),
                    null,
                    candidateHash);
        }
        SemanticCatalog catalog = authorized.catalog();

        QueryValidationResult domainResult =
                validateDomains(candidate, subject, authorized, candidateHash);
        if (domainResult != null) {
            return domainResult;
        }
        QueryValidationResult ambiguityResult =
                validateAmbiguities(candidate, subject, authorized, candidateHash);
        if (ambiguityResult != null) {
            return ambiguityResult;
        }

        Map<String, SemanticCatalog.Metric> metrics = indexMetrics(catalog);
        Map<String, SemanticCatalog.Dimension> dimensions = indexDimensions(catalog);
        if (!metrics.keySet().containsAll(candidate.metricIds())
                || !dimensions.keySet().containsAll(candidate.dimensionIds())
                || !dimensions
                        .keySet()
                        .containsAll(
                                candidate.filters().stream()
                                        .map(QueryIr.QueryFilter::fieldId)
                                        .toList())) {
            return reject(candidate, subject, authorized, candidateHash, ASSET_UNAVAILABLE);
        }

        Set<String> referencedDimensions = referencedDimensions(candidate);
        if (candidate.timeRange() != null
                && !dimensions.containsKey(candidate.timeRange().fieldId())) {
            return reject(candidate, subject, authorized, candidateHash, ASSET_UNAVAILABLE);
        }
        if (!dimensionsAvailableForMetrics(candidate, metrics, referencedDimensions)) {
            return reject(
                    candidate,
                    subject,
                    authorized,
                    candidateHash,
                    "DIMENSION_NOT_AVAILABLE_FOR_METRIC");
        }
        if (!validFilters(candidate.filters(), dimensions, catalog.enumSets())) {
            return reject(candidate, subject, authorized, candidateHash, "FILTER_TYPE_INVALID");
        }

        QueryValidationResult timeResult =
                validateTime(candidate, subject, authorized, metrics, dimensions, candidateHash);
        if (timeResult != null) {
            return timeResult;
        }
        if (!validSortsAndTopN(candidate, metrics, dimensions)) {
            return reject(candidate, subject, authorized, candidateHash, "ORDERING_INVALID");
        }
        if (!joinable(candidate, catalog, metrics, dimensions)) {
            return reject(candidate, subject, authorized, candidateHash, "JOIN_PATH_UNAVAILABLE");
        }
        if (candidate.limit() > authorized.dataConstraints().maxRows()) {
            return reject(candidate, subject, authorized, candidateHash, "LIMIT_EXCEEDS_POLICY");
        }

        QueryIr normalized = normalize(candidate, dimensions);
        String normalizedHash = hash(normalized);
        return outcome(
                candidate,
                subject,
                QueryValidationResult.Status.VALID,
                normalized,
                normalizedHash,
                null,
                List.of("IR_VALID"),
                authorized,
                candidateHash);
    }

    private boolean structurallyValid(QueryIr candidate) {
        Set<ConstraintViolation<QueryIr>> violations = validator.validate(candidate);
        return violations.isEmpty()
                && !hasDuplicates(candidate.metricIds())
                && !hasDuplicates(candidate.dimensionIds())
                && !hasDuplicates(candidate.domainIds())
                && candidate.filters().stream().allMatch(filter -> !hasDuplicates(filter.values()));
    }

    private QueryValidationResult validateDomains(
            QueryIr candidate,
            SubjectContext subject,
            AuthorizedSemanticCatalog authorized,
            String candidateHash) {
        String authorizedDomain = authorized.catalog().domains().getFirst().domainId();
        if (candidate.domainIds().isEmpty()) {
            ClarificationRequest clarification =
                    clarification(
                            candidate,
                            "DOMAIN_REQUIRED",
                            ClarificationRequest.ClarificationType.MULTIPLE_DOMAINS,
                            List.of(authorizedDomain));
            return clarify(candidate, subject, authorized, candidateHash, clarification);
        }
        if (candidate.domainIds().size() > 1) {
            ClarificationRequest clarification =
                    clarification(
                            candidate,
                            "MULTIPLE_DOMAINS",
                            ClarificationRequest.ClarificationType.MULTIPLE_DOMAINS,
                            candidate.domainIds());
            return clarify(candidate, subject, authorized, candidateHash, clarification);
        }
        if (!candidate.domainIds().getFirst().equals(authorizedDomain)) {
            return reject(candidate, subject, authorized, candidateHash, ASSET_UNAVAILABLE);
        }
        return null;
    }

    private QueryValidationResult validateAmbiguities(
            QueryIr candidate,
            SubjectContext subject,
            AuthorizedSemanticCatalog authorized,
            String candidateHash) {
        if (candidate.ambiguities().isEmpty()) {
            return candidate.clarificationState() == QueryIr.ClarificationState.REQUIRED
                    ? reject(
                            candidate,
                            subject,
                            authorized,
                            candidateHash,
                            "CLARIFICATION_STATE_INVALID")
                    : null;
        }
        Set<String> visibleAssets = new HashSet<>();
        authorized.catalog().metrics().stream()
                .map(SemanticCatalog.Metric::metricId)
                .forEach(visibleAssets::add);
        authorized.catalog().dimensions().stream()
                .map(SemanticCatalog.Dimension::dimensionId)
                .forEach(visibleAssets::add);
        authorized.catalog().domains().stream()
                .map(SemanticCatalog.Domain::domainId)
                .forEach(visibleAssets::add);

        List<ClarificationRequest.ClarificationQuestion> questions = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        for (QueryIr.Ambiguity ambiguity : candidate.ambiguities()) {
            List<String> candidates =
                    ambiguity.candidateIds().stream()
                            .filter(
                                    candidateId ->
                                            ambiguity.type()
                                                            == QueryIr.AmbiguityType
                                                                    .SEMANTIC_VERSION
                                                    || visibleAssets.contains(candidateId))
                            .sorted()
                            .distinct()
                            .toList();
            if (candidates.size() < 2) {
                return reject(candidate, subject, authorized, candidateHash, ASSET_UNAVAILABLE);
            }
            ClarificationRequest.ClarificationType type = clarificationType(ambiguity.type());
            String reason = type.name();
            reasons.add(reason);
            questions.add(
                    new ClarificationRequest.ClarificationQuestion(
                            clarificationId(candidate.queryId(), reason), type, candidates));
        }
        ClarificationRequest clarification =
                new ClarificationRequest(
                        ContractVersions.V1,
                        candidate.queryId(),
                        reasons.stream().distinct().sorted().toList(),
                        questions.stream()
                                .sorted(
                                        Comparator.comparing(
                                                ClarificationRequest.ClarificationQuestion
                                                        ::clarificationId))
                                .toList());
        return clarify(candidate, subject, authorized, candidateHash, clarification);
    }

    private QueryValidationResult validateTime(
            QueryIr candidate,
            SubjectContext subject,
            AuthorizedSemanticCatalog authorized,
            Map<String, SemanticCatalog.Metric> metrics,
            Map<String, SemanticCatalog.Dimension> dimensions,
            String candidateHash) {
        Set<String> defaultTimeDimensions =
                candidate.metricIds().stream()
                        .map(metrics::get)
                        .map(SemanticCatalog.Metric::defaultTimeDimensionId)
                        .filter(Objects::nonNull)
                        .collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        if (candidate.timeRange() == null) {
            ClarificationRequest clarification =
                    clarification(
                            candidate,
                            "TIME_RANGE_REQUIRED",
                            ClarificationRequest.ClarificationType.MISSING_TIME_RANGE,
                            new ArrayList<>(defaultTimeDimensions));
            return clarify(candidate, subject, authorized, candidateHash, clarification);
        }
        SemanticCatalog.Dimension timeDimension = dimensions.get(candidate.timeRange().fieldId());
        if (timeDimension == null
                || !timeDimension.timeDimension()
                || !defaultTimeDimensions.contains(timeDimension.dimensionId())
                || !validTimeRange(candidate.timeRange())) {
            return reject(candidate, subject, authorized, candidateHash, "TIME_RANGE_INVALID");
        }
        if (candidate.comparison() != null && candidate.timeRange() == null) {
            return reject(
                    candidate,
                    subject,
                    authorized,
                    candidateHash,
                    "COMPARISON_REQUIRES_TIME_RANGE");
        }
        return null;
    }

    private static boolean dimensionsAvailableForMetrics(
            QueryIr candidate,
            Map<String, SemanticCatalog.Metric> metrics,
            Set<String> referencedDimensions) {
        return candidate.metricIds().stream()
                .map(metrics::get)
                .allMatch(
                        metric -> metric.availableDimensionIds().containsAll(referencedDimensions));
    }

    private static Map<String, SemanticCatalog.Metric> indexMetrics(SemanticCatalog catalog) {
        return catalog.metrics().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                SemanticCatalog.Metric::metricId, metric -> metric));
    }

    private static Map<String, SemanticCatalog.Dimension> indexDimensions(SemanticCatalog catalog) {
        return catalog.dimensions().stream()
                .collect(
                        java.util.stream.Collectors.toUnmodifiableMap(
                                SemanticCatalog.Dimension::dimensionId, dimension -> dimension));
    }

    private static boolean validFilters(
            List<QueryIr.QueryFilter> filters,
            Map<String, SemanticCatalog.Dimension> dimensions,
            List<SemanticCatalog.EnumSetDefinition> enumSets) {
        Map<String, Set<String>> enumValues =
                enumSets.stream()
                        .collect(
                                java.util.stream.Collectors.toUnmodifiableMap(
                                        SemanticCatalog.EnumSetDefinition::enumSetId,
                                        enumSet ->
                                                enumSet.values().stream()
                                                        .map(SemanticCatalog.EnumValue::value)
                                                        .collect(
                                                                java.util.stream.Collectors
                                                                        .toUnmodifiableSet())));
        for (QueryIr.QueryFilter filter : filters) {
            SemanticCatalog.Dimension dimension = dimensions.get(filter.fieldId());
            if (dimension == null
                    || !validArity(filter)
                    || !operatorSupports(filter.operator(), dimension.dataType())
                    || !filter.values().stream()
                            .allMatch(value -> valueMatches(value, dimension.dataType()))) {
                return false;
            }
            if (dimension.enumSetId() != null
                    && !enumValues
                            .getOrDefault(dimension.enumSetId(), Set.of())
                            .containsAll(filter.values())) {
                return false;
            }
        }
        return true;
    }

    private static boolean validArity(QueryIr.QueryFilter filter) {
        return switch (filter.operator()) {
            case BETWEEN -> filter.values().size() == 2;
            case IN -> !filter.values().isEmpty();
            default -> filter.values().size() == 1;
        };
    }

    private static boolean operatorSupports(
            QueryIr.FilterOperator operator, SemanticCatalog.DataType type) {
        if (operator == QueryIr.FilterOperator.EQ
                || operator == QueryIr.FilterOperator.NE
                || operator == QueryIr.FilterOperator.IN) {
            return true;
        }
        return type == SemanticCatalog.DataType.INTEGER
                || type == SemanticCatalog.DataType.DECIMAL
                || type == SemanticCatalog.DataType.DATE
                || type == SemanticCatalog.DataType.TIMESTAMP;
    }

    private static boolean valueMatches(String value, SemanticCatalog.DataType type) {
        try {
            switch (type) {
                case STRING -> {
                    return !value.isBlank();
                }
                case INTEGER -> new BigInteger(value);
                case DECIMAL -> new BigDecimal(value);
                case DATE -> LocalDate.parse(value);
                case TIMESTAMP -> OffsetDateTime.parse(value);
                case BOOLEAN -> {
                    return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
                }
                default -> {
                    return false;
                }
            }
            return true;
        } catch (NumberFormatException | DateTimeParseException ignored) {
            return false;
        }
    }

    private static boolean validTimeRange(QueryIr.TimeRange range) {
        try {
            ZoneId.of(range.timeZone());
        } catch (java.time.DateTimeException ignored) {
            return false;
        }
        return !range.start().isAfter(range.end());
    }

    private static boolean validSortsAndTopN(
            QueryIr candidate,
            Map<String, SemanticCatalog.Metric> metrics,
            Map<String, SemanticCatalog.Dimension> dimensions) {
        Set<String> selected = new HashSet<>(candidate.metricIds());
        selected.addAll(candidate.dimensionIds());
        boolean validSorts =
                candidate.sorts().stream()
                        .map(QueryIr.QuerySort::fieldId)
                        .allMatch(
                                field ->
                                        selected.contains(field)
                                                && (metrics.containsKey(field)
                                                        || dimensions.containsKey(field)));
        return validSorts
                && (candidate.topN() == null
                        || (!candidate.sorts().isEmpty() && candidate.topN() <= candidate.limit()));
    }

    private static boolean joinable(
            QueryIr candidate,
            SemanticCatalog catalog,
            Map<String, SemanticCatalog.Metric> metrics,
            Map<String, SemanticCatalog.Dimension> dimensions) {
        Set<String> datasets = new TreeSet<>();
        candidate.metricIds().stream()
                .map(metrics::get)
                .map(SemanticCatalog.Metric::requiredDatasetIds)
                .forEach(datasets::addAll);
        referencedDimensions(candidate).stream()
                .map(dimensions::get)
                .filter(Objects::nonNull)
                .map(SemanticCatalog.Dimension::datasetId)
                .forEach(datasets::add);
        return new JoinGraph(catalog).resolve(datasets).isPresent();
    }

    private static Set<String> referencedDimensions(QueryIr candidate) {
        Set<String> dimensions = new LinkedHashSet<>(candidate.dimensionIds());
        candidate.filters().stream().map(QueryIr.QueryFilter::fieldId).forEach(dimensions::add);
        if (candidate.timeRange() != null) {
            dimensions.add(candidate.timeRange().fieldId());
        }
        return Set.copyOf(dimensions);
    }

    private QueryIr normalize(
            QueryIr candidate, Map<String, SemanticCatalog.Dimension> dimensions) {
        List<QueryIr.QueryFilter> filters =
                candidate.filters().stream()
                        .map(filter -> normalizeFilter(filter, dimensions.get(filter.fieldId())))
                        .sorted(
                                Comparator.comparing(QueryIr.QueryFilter::fieldId)
                                        .thenComparing(filter -> filter.operator().name())
                                        .thenComparing(
                                                filter -> String.join("\u0000", filter.values())))
                        .toList();
        List<QueryIr.Ambiguity> ambiguities =
                candidate.ambiguities().stream()
                        .map(
                                ambiguity ->
                                        new QueryIr.Ambiguity(
                                                ambiguity.type(),
                                                ambiguity.candidateIds().stream()
                                                        .map(String::trim)
                                                        .sorted()
                                                        .toList()))
                        .sorted(Comparator.comparing(ambiguity -> ambiguity.type().name()))
                        .toList();
        QueryIr.TimeRange timeRange = candidate.timeRange();
        if (timeRange != null) {
            timeRange =
                    new QueryIr.TimeRange(
                            timeRange.fieldId().trim(),
                            timeRange.start(),
                            timeRange.end(),
                            ZoneId.of(timeRange.timeZone()).getId(),
                            timeRange.granularity());
        }
        return new QueryIr(
                candidate.contractVersion(),
                candidate.irVersion(),
                candidate.queryId().trim(),
                candidate.semanticModelVersion().trim(),
                sorted(candidate.metricIds()),
                sorted(candidate.dimensionIds()),
                filters,
                candidate.limit(),
                sorted(candidate.domainIds()),
                timeRange,
                candidate.comparison(),
                candidate.sorts().stream()
                        .map(sort -> new QueryIr.QuerySort(sort.fieldId().trim(), sort.direction()))
                        .toList(),
                candidate.topN(),
                candidate.confidence() == null ? null : candidate.confidence().stripTrailingZeros(),
                candidate.clarificationState() == null
                        ? QueryIr.ClarificationState.READY
                        : candidate.clarificationState(),
                ambiguities);
    }

    private static QueryIr.QueryFilter normalizeFilter(
            QueryIr.QueryFilter filter, SemanticCatalog.Dimension dimension) {
        List<String> values =
                filter.values().stream()
                        .map(value -> normalizeValue(value.trim(), dimension.dataType()))
                        .toList();
        if (filter.operator() == QueryIr.FilterOperator.IN) {
            values = values.stream().sorted().toList();
        }
        return new QueryIr.QueryFilter(filter.fieldId().trim(), filter.operator(), values);
    }

    private static String normalizeValue(String value, SemanticCatalog.DataType type) {
        return switch (type) {
            case STRING -> value;
            case INTEGER -> new BigInteger(value).toString();
            case DECIMAL -> new BigDecimal(value).stripTrailingZeros().toPlainString();
            case DATE -> LocalDate.parse(value).toString();
            case TIMESTAMP -> OffsetDateTime.parse(value).toInstant().toString();
            case BOOLEAN -> Boolean.toString(Boolean.parseBoolean(value));
        };
    }

    private QueryValidationResult reject(
            QueryIr candidate,
            SubjectContext subject,
            AuthorizedSemanticCatalog authorized,
            String candidateHash,
            String reason) {
        return outcome(
                candidate,
                subject,
                QueryValidationResult.Status.REJECTED,
                null,
                null,
                null,
                List.of(reason),
                authorized,
                candidateHash);
    }

    private QueryValidationResult clarify(
            QueryIr candidate,
            SubjectContext subject,
            AuthorizedSemanticCatalog authorized,
            String candidateHash,
            ClarificationRequest clarification) {
        return outcome(
                candidate,
                subject,
                QueryValidationResult.Status.CLARIFICATION_REQUIRED,
                null,
                null,
                clarification,
                clarification.reasonCodes(),
                authorized,
                candidateHash);
    }

    private QueryValidationResult outcome(
            QueryIr candidate,
            SubjectContext subject,
            QueryValidationResult.Status status,
            QueryIr normalized,
            String normalizedHash,
            ClarificationRequest clarification,
            List<String> reasons,
            AuthorizedSemanticCatalog authorized,
            String candidateHash) {
        String policyVersion = authorized == null ? null : authorized.policyVersion();
        QueryValidationResult result =
                new QueryValidationResult(
                        ContractVersions.V1,
                        status,
                        normalized,
                        normalizedHash,
                        clarification,
                        reasons,
                        candidate.semanticModelVersion(),
                        policyVersion);
        List<AuditEvent.AuditAttribute> attributes = new ArrayList<>();
        attributes.add(new AuditEvent.AuditAttribute("candidate_ir_hash", candidateHash));
        if (normalizedHash != null) {
            attributes.add(new AuditEvent.AuditAttribute("normalized_ir_hash", normalizedHash));
        }
        attributes.add(new AuditEvent.AuditAttribute("validation_outcome", status.name()));
        attributes.add(
                new AuditEvent.AuditAttribute(
                        "semantic_version", candidate.semanticModelVersion()));
        attributes.add(
                new AuditEvent.AuditAttribute(
                        "policy_version", policyVersion == null ? "unavailable" : policyVersion));
        attributes.add(new AuditEvent.AuditAttribute("reason_code", reasons.getFirst()));
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.QUERY_IR_VALIDATION,
                        subject.subjectId(),
                        switch (status) {
                            case VALID -> AuditEvent.Outcome.SUCCESS;
                            case CLARIFICATION_REQUIRED -> AuditEvent.Outcome.FAILED;
                            case REJECTED -> AuditEvent.Outcome.DENIED;
                        },
                        "query_ir",
                        safeResourceId(candidate.queryId(), candidateHash),
                        attributes));
        return result;
    }

    private String hash(Object value) {
        try {
            return sha256(objectMapper.writeValueAsBytes(value));
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not canonicalize Query IR", exception);
        }
    }

    private static String sha256(byte[] value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static ClarificationRequest clarification(
            QueryIr candidate,
            String reason,
            ClarificationRequest.ClarificationType type,
            List<String> candidates) {
        return new ClarificationRequest(
                ContractVersions.V1,
                candidate.queryId(),
                List.of(reason),
                List.of(
                        new ClarificationRequest.ClarificationQuestion(
                                clarificationId(candidate.queryId(), reason),
                                type,
                                candidates.stream().sorted().distinct().toList())));
    }

    private static ClarificationRequest.ClarificationType clarificationType(
            QueryIr.AmbiguityType type) {
        return switch (type) {
            case METRIC -> ClarificationRequest.ClarificationType.METRIC_AMBIGUITY;
            case DOMAIN -> ClarificationRequest.ClarificationType.MULTIPLE_DOMAINS;
            case SEMANTIC_VERSION ->
                    ClarificationRequest.ClarificationType.SEMANTIC_VERSION_AMBIGUITY;
        };
    }

    private static String clarificationId(String queryId, String reason) {
        return "clarify-"
                + sha256((queryId + ":" + reason).getBytes(StandardCharsets.UTF_8))
                        .substring(0, 24);
    }

    private static String safeResourceId(String queryId, String candidateHash) {
        if (queryId != null && !queryId.isBlank()) {
            return queryId.length() <= 128 ? queryId : queryId.substring(0, 128);
        }
        return "candidate-" + candidateHash.substring(0, 24);
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().map(String::trim).sorted().toList();
    }

    private static boolean hasDuplicates(List<?> values) {
        return new HashSet<>(values).size() != values.size();
    }
}
