package com.huaweidb.schema.internal;

import com.huaweidb.config.SchemaRetrievalProperties;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.schema.AuthorizedSchemaContext;
import com.huaweidb.schema.AuthorizedSchemaContext.DeniedAssetType;
import com.huaweidb.schema.AuthorizedSchemaRetriever;
import com.huaweidb.schema.RetrievedSchemaChunk;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultAuthorizedSchemaRetriever implements AuthorizedSchemaRetriever {

    private static final Pattern TOKEN_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_:.]+");

    private final SemanticCatalogService catalogService;
    private final SchemaRetrievalProperties properties;
    private final JdbcTemplate jdbcTemplate;

    DefaultAuthorizedSchemaRetriever(
            SemanticCatalogService catalogService,
            SchemaRetrievalProperties properties,
            JdbcTemplate jdbcTemplate) {
        this.catalogService = catalogService;
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public AuthorizedSchemaContext retrieve(
            String question,
            String semanticModelVersion,
            SubjectContext subject,
            RequestContext requestContext) {
        AuthorizedSemanticCatalog authorized =
                catalogService.loadAuthorizedCatalog(semanticModelVersion, subject, requestContext);
        SemanticCatalog catalog = authorized.catalog();
        Set<String> datasetIds =
                catalog.datasets().stream()
                        .map(SemanticCatalog.Dataset::datasetId)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Map<String, String> datasetDomainIds =
                catalog.datasets().stream()
                        .collect(
                                java.util.stream.Collectors.toUnmodifiableMap(
                                        SemanticCatalog.Dataset::datasetId,
                                        SemanticCatalog.Dataset::domainId));
        Set<String> fieldIds = promptFieldIds(catalog);
        String snapshotFingerprint = snapshotFingerprint(semanticModelVersion);
        List<Candidate> candidates = new ArrayList<>();
        candidates.addAll(semanticCandidates(catalog));
        candidates.addAll(
                physicalCandidates(semanticModelVersion, datasetIds, fieldIds, datasetDomainIds));
        List<RetrievedSchemaChunk> chunks =
                rank(question, candidates, requiredSemanticAssetIds(question, catalog));
        List<DeniedAssetType> deniedAssetTypes =
                deniedAssetTypes(question, semanticModelVersion, catalog);
        String retrievalVersion =
                sha256(
                        String.join(
                                "|",
                                semanticModelVersion,
                                catalog.semanticVersion(),
                                authorized.policyVersion(),
                                snapshotFingerprint,
                                properties.embeddingVersion()));
        return new AuthorizedSchemaContext(
                semanticModelVersion,
                catalog.semanticVersion(),
                authorized.policyVersion(),
                retrievalVersion,
                authorized.dataConstraints().maxRows(),
                deniedAssetTypes,
                chunks);
    }

    private List<DeniedAssetType> deniedAssetTypes(
            String question, String semanticModelVersion, SemanticCatalog authorizedCatalog) {
        Set<String> authorizedAssetIds = new HashSet<>();
        authorizedCatalog.metrics().stream()
                .map(SemanticCatalog.Metric::metricId)
                .forEach(authorizedAssetIds::add);
        authorizedCatalog.dimensions().stream()
                .map(SemanticCatalog.Dimension::dimensionId)
                .forEach(authorizedAssetIds::add);

        List<SemanticAssetPhraseRow> phrases = new ArrayList<>();
        phrases.addAll(
                jdbcTemplate.query(
                        """
                        SELECT term AS phrase, asset_type, asset_id
                        FROM metadata.semantic_terms
                        WHERE semantic_model_version = ?
                          AND asset_type IN ('METRIC', 'DIMENSION')
                        ORDER BY term_id
                        """,
                        DataClassRowMapper.newInstance(SemanticAssetPhraseRow.class),
                        semanticModelVersion));
        phrases.addAll(
                jdbcTemplate.query(
                        """
                        SELECT display_name AS phrase, 'METRIC' AS asset_type,
                               metric_id AS asset_id
                        FROM metadata.semantic_metrics
                        WHERE semantic_model_version = ? AND status = 'ACTIVE'
                        ORDER BY metric_id
                        """,
                        DataClassRowMapper.newInstance(SemanticAssetPhraseRow.class),
                        semanticModelVersion));
        phrases.addAll(
                jdbcTemplate.query(
                        """
                        SELECT display_name AS phrase, 'DIMENSION' AS asset_type,
                               dimension_id AS asset_id
                        FROM metadata.semantic_dimensions
                        WHERE semantic_model_version = ? AND status = 'ACTIVE'
                        ORDER BY dimension_id
                        """,
                        DataClassRowMapper.newInstance(SemanticAssetPhraseRow.class),
                        semanticModelVersion));

        String normalizedQuestion = normalize(question);
        List<SemanticAssetMatch> matches =
                phrases.stream()
                        .map(
                                row ->
                                        new SemanticAssetMatch(
                                                row,
                                                normalize(row.phrase()),
                                                normalizedQuestion.contains(
                                                        normalize(row.assetId()))))
                        .filter(
                                match ->
                                        !match.phrase().isBlank()
                                                && (match.assetIdMatch()
                                                        || normalizedQuestion.contains(
                                                                match.phrase())))
                        .toList();
        return matches.stream()
                .filter(match -> !shadowedByLongerPhrase(match, matches))
                .filter(match -> !authorizedAssetIds.contains(match.row().assetId()))
                .filter(
                        match ->
                                matches.stream()
                                        .filter(
                                                candidate ->
                                                        candidate.phrase().equals(match.phrase()))
                                        .noneMatch(
                                                candidate ->
                                                        authorizedAssetIds.contains(
                                                                candidate.row().assetId())))
                .map(match -> DeniedAssetType.valueOf(match.row().assetType()))
                .distinct()
                .sorted()
                .toList();
    }

    private static boolean shadowedByLongerPhrase(
            SemanticAssetMatch match, List<SemanticAssetMatch> matches) {
        return !match.assetIdMatch()
                && matches.stream()
                        .filter(candidate -> !candidate.assetIdMatch())
                        .anyMatch(
                                candidate ->
                                        candidate.phrase().length() > match.phrase().length()
                                                && candidate.phrase().contains(match.phrase()));
    }

    private List<Candidate> physicalCandidates(
            String version,
            Set<String> datasetIds,
            Set<String> fieldIds,
            Map<String, String> datasetDomainIds) {
        if (datasetIds.isEmpty()) {
            return List.of();
        }
        String datasetPlaceholders =
                String.join(",", java.util.Collections.nCopies(datasetIds.size(), "?"));
        String fieldCondition;
        List<Object> arguments = new ArrayList<>();
        arguments.add(version);
        arguments.addAll(datasetIds.stream().sorted().toList());
        if (fieldIds.isEmpty()) {
            fieldCondition = "field_id IS NULL";
        } else {
            String fieldPlaceholders =
                    String.join(",", java.util.Collections.nCopies(fieldIds.size(), "?"));
            fieldCondition = "(field_id IS NULL OR field_id IN (" + fieldPlaceholders + "))";
            arguments.addAll(fieldIds.stream().sorted().toList());
        }
        arguments.add(properties.embeddingVersion());
        arguments.add(properties.candidateLimit());
        String sql =
                """
                SELECT asset_key, asset_type, dataset_id, field_id, display_text, embedding_vector
                FROM metadata.physical_schema_assets
                WHERE semantic_model_version = ? AND active = TRUE
                  AND dataset_id IN (__DATASET_PLACEHOLDERS__) AND __FIELD_CONDITION__
                  AND embedding_version = ?
                ORDER BY asset_key
                LIMIT ?
                """
                        .replace("__DATASET_PLACEHOLDERS__", datasetPlaceholders)
                        .replace("__FIELD_CONDITION__", fieldCondition);
        return jdbcTemplate
                .query(
                        sql,
                        DataClassRowMapper.newInstance(PhysicalCandidateRow.class),
                        arguments.toArray())
                .stream()
                .map(
                        row ->
                                new Candidate(
                                        row.assetKey(),
                                        row.assetType(),
                                        datasetDomainIds.get(row.datasetId()),
                                        row.datasetId(),
                                        row.fieldId(),
                                        row.displayText(),
                                        HashEmbedding.decode(
                                                row.embeddingVector(),
                                                properties.embeddingDimensions()),
                                        List.of()))
                .toList();
    }

    private static List<Candidate> semanticCandidates(SemanticCatalog catalog) {
        Map<String, List<String>> terms = new LinkedHashMap<>();
        catalog.terms()
                .forEach(
                        term ->
                                terms.computeIfAbsent(term.assetId(), ignored -> new ArrayList<>())
                                        .add(term.term()));
        List<Candidate> candidates = new ArrayList<>();
        for (SemanticCatalog.Metric metric : catalog.metrics()) {
            String content =
                    "metric "
                            + metric.metricId()
                            + " name "
                            + metric.displayName()
                            + " domain "
                            + metric.domainId()
                            + " aggregation "
                            + metric.aggregation()
                            + " unit "
                            + metric.unit()
                            + " default_time_dimension "
                            + metric.defaultTimeDimensionId()
                            + " dimensions "
                            + metric.availableDimensionIds();
            candidates.add(
                    new Candidate(
                            metric.metricId(),
                            "METRIC",
                            metric.domainId(),
                            metric.datasetId(),
                            null,
                            content,
                            null,
                            terms.getOrDefault(metric.metricId(), List.of())));
        }
        for (SemanticCatalog.Dimension dimension : catalog.dimensions()) {
            String content =
                    "dimension "
                            + dimension.dimensionId()
                            + " name "
                            + dimension.displayName()
                            + " type "
                            + dimension.dataType();
            candidates.add(
                    new Candidate(
                            dimension.dimensionId(),
                            "DIMENSION",
                            dimension.domainId(),
                            dimension.datasetId(),
                            dimension.fieldId(),
                            content,
                            null,
                            terms.getOrDefault(dimension.dimensionId(), List.of())));
        }
        return List.copyOf(candidates);
    }

    private List<RetrievedSchemaChunk> rank(
            String question, List<Candidate> candidates, Set<String> requiredAssetIds) {
        String normalizedQuestion = normalize(question);
        Set<String> questionTokens = tokens(normalizedQuestion);
        double[] questionVector =
                HashEmbedding.embed(normalizedQuestion, properties.embeddingDimensions());
        return candidates.stream()
                .map(
                        candidate ->
                                score(
                                        candidate,
                                        normalizedQuestion,
                                        questionTokens,
                                        questionVector,
                                        requiredAssetIds))
                .filter(scored -> scored.score() > 0)
                .sorted(
                        Comparator.comparingDouble(ScoredCandidate::score)
                                .reversed()
                                .thenComparing(scored -> scored.candidate().assetKey()))
                .limit(properties.maximumChunks())
                .map(
                        scored ->
                                new RetrievedSchemaChunk(
                                        scored.candidate().assetKey(),
                                        scored.candidate().assetType(),
                                        scored.candidate().domainId(),
                                        scored.candidate().datasetId(),
                                        scored.candidate().fieldId(),
                                        scored.candidate().content(),
                                        BigDecimal.valueOf(scored.score())
                                                .setScale(6, RoundingMode.HALF_UP),
                                        scored.reasons()))
                .toList();
    }

    private ScoredCandidate score(
            Candidate candidate,
            String question,
            Set<String> questionTokens,
            double[] questionVector,
            Set<String> requiredAssetIds) {
        String normalizedContent = normalize(candidate.content());
        List<String> reasons = new ArrayList<>();
        double score = 0;
        if (requiredAssetIds.contains(candidate.assetKey())) {
            score += 8;
            reasons.add("SEMANTIC_DEPENDENCY");
        }
        if (question.contains(normalize(candidate.assetKey()))) {
            score += 4;
            reasons.add("EXACT_ASSET_ID");
        }
        if (candidate.terms().stream()
                .map(DefaultAuthorizedSchemaRetriever::normalize)
                .anyMatch(term -> !term.isBlank() && question.contains(term))) {
            score += 3;
            reasons.add("SEMANTIC_TERM");
        }
        Set<String> candidateTokens =
                tokens(normalizedContent + " " + String.join(" ", candidate.terms()));
        long overlap = questionTokens.stream().filter(candidateTokens::contains).count();
        if (overlap > 0) {
            score += Math.min(2, overlap * 0.5);
            reasons.add("TOKEN_OVERLAP");
        }
        double[] vector =
                candidate.vector() == null
                        ? HashEmbedding.embed(normalizedContent, properties.embeddingDimensions())
                        : candidate.vector();
        double similarity = HashEmbedding.cosine(questionVector, vector);
        if (similarity > 0) {
            score += similarity;
            reasons.add("VECTOR_SIMILARITY");
        }
        return new ScoredCandidate(candidate, score, List.copyOf(reasons));
    }

    private static Set<String> requiredSemanticAssetIds(String question, SemanticCatalog catalog) {
        String normalizedQuestion = normalize(question);
        Set<String> required = new HashSet<>();
        catalog.terms().stream()
                .filter(term -> normalizedQuestion.contains(normalize(term.term())))
                .map(SemanticCatalog.Term::assetId)
                .forEach(required::add);
        catalog.metrics().stream()
                .filter(
                        metric ->
                                normalizedQuestion.contains(normalize(metric.metricId()))
                                        || normalizedQuestion.contains(
                                                normalize(metric.displayName())))
                .map(SemanticCatalog.Metric::metricId)
                .forEach(required::add);
        catalog.dimensions().stream()
                .filter(
                        dimension ->
                                normalizedQuestion.contains(normalize(dimension.dimensionId()))
                                        || normalizedQuestion.contains(
                                                normalize(dimension.displayName())))
                .map(SemanticCatalog.Dimension::dimensionId)
                .forEach(required::add);

        catalog.metrics().stream()
                .filter(metric -> required.contains(metric.metricId()))
                .map(SemanticCatalog.Metric::defaultTimeDimensionId)
                .filter(java.util.Objects::nonNull)
                .forEach(required::add);
        return Set.copyOf(required);
    }

    private String snapshotFingerprint(String version) {
        List<String> fingerprints =
                jdbcTemplate.queryForList(
                        """
                SELECT snapshot_fingerprint FROM metadata.schema_sync_runs
                WHERE data_source_id = ? AND semantic_model_version = ?
                """,
                        String.class,
                        properties.dataSourceId(),
                        version);
        return fingerprints.isEmpty() ? "unavailable" : fingerprints.getFirst();
    }

    private static Set<String> promptFieldIds(SemanticCatalog catalog) {
        Set<String> fields = new HashSet<>();
        catalog.dimensions().stream().map(SemanticCatalog.Dimension::fieldId).forEach(fields::add);
        catalog.metrics().stream()
                .flatMap(metric -> metric.formulaNodes().stream())
                .map(SemanticCatalog.FormulaNode::fieldId)
                .filter(java.util.Objects::nonNull)
                .forEach(fields::add);
        catalog.joins()
                .forEach(
                        join -> {
                            fields.add(join.leftFieldId());
                            fields.add(join.rightFieldId());
                        });
        return Set.copyOf(fields);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();
    }

    private static Set<String> tokens(String value) {
        return ArraysSupport.tokens(TOKEN_SEPARATOR.split(value));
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

    private record Candidate(
            String assetKey,
            String assetType,
            String domainId,
            String datasetId,
            String fieldId,
            String content,
            double[] vector,
            List<String> terms) {}

    private record ScoredCandidate(Candidate candidate, double score, List<String> reasons) {}

    private record PhysicalCandidateRow(
            String assetKey,
            String assetType,
            String datasetId,
            String fieldId,
            String displayText,
            String embeddingVector) {}

    private record SemanticAssetPhraseRow(String phrase, String assetType, String assetId) {}

    private record SemanticAssetMatch(
            SemanticAssetPhraseRow row, String phrase, boolean assetIdMatch) {}

    private static final class ArraysSupport {
        private ArraysSupport() {
            throw new UnsupportedOperationException("Utility class");
        }

        static Set<String> tokens(String[] values) {
            return java.util.Arrays.stream(values)
                    .filter(value -> !value.isBlank())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }
}
