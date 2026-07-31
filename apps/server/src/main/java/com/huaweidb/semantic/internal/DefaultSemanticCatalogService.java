package com.huaweidb.semantic.internal;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import com.huaweidb.semantic.SemanticCatalogUnavailableException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DefaultSemanticCatalogService implements SemanticCatalogService {

    private final SemanticCatalogRepository repository;
    private final PolicyDecisionPoint policyDecisionPoint;

    DefaultSemanticCatalogService(
            SemanticCatalogRepository repository, PolicyDecisionPoint policyDecisionPoint) {
        this.repository = repository;
        this.policyDecisionPoint = policyDecisionPoint;
    }

    @Override
    @Transactional(readOnly = true)
    public AuthorizedSemanticCatalog loadAuthorizedCatalog(
            String semanticModelVersion, SubjectContext subject, RequestContext requestContext) {
        SemanticCatalog raw =
                repository
                        .findPublished(semanticModelVersion)
                        .orElseThrow(SemanticCatalogUnavailableException::new);
        if (!MetricFormulaValidator.isValid(raw.metrics())) {
            throw new SemanticCatalogUnavailableException();
        }
        SemanticCatalog.Domain domain = raw.domains().getFirst();
        PolicyDecision domainDecision =
                evaluate(subject, requestContext, "domain:" + domain.domainId());
        if (!allowed(domainDecision) || !hasClearance(subject, domain.classification())) {
            throw new SemanticCatalogUnavailableException();
        }
        Set<String> accessibleDatasetIds =
                raw.datasets().stream()
                        .filter(dataset -> hasClearance(subject, dataset.classification()))
                        .map(SemanticCatalog.Dataset::datasetId)
                        .collect(Collectors.toUnmodifiableSet());

        List<SemanticCatalog.Metric> metrics =
                raw.metrics().stream()
                        .filter(metric -> hasClearance(subject, metric.classification()))
                        .filter(
                                metric ->
                                        accessibleDatasetIds.containsAll(
                                                metric.requiredDatasetIds()))
                        .filter(
                                metric ->
                                        authorizedAsset(
                                                subject,
                                                requestContext,
                                                metric.metricId(),
                                                domainDecision.policyVersion()))
                        .toList();
        List<SemanticCatalog.Dimension> dimensions =
                raw.dimensions().stream()
                        .filter(dimension -> hasClearance(subject, dimension.classification()))
                        .filter(dimension -> accessibleDatasetIds.contains(dimension.datasetId()))
                        .filter(
                                dimension ->
                                        authorizedAsset(
                                                subject,
                                                requestContext,
                                                dimension.dimensionId(),
                                                domainDecision.policyVersion()))
                        .toList();
        Set<String> dimensionIds =
                dimensions.stream()
                        .map(SemanticCatalog.Dimension::dimensionId)
                        .collect(Collectors.toUnmodifiableSet());
        metrics = metrics.stream().map(metric -> filterDimensions(metric, dimensionIds)).toList();

        List<SemanticCatalog.Dataset> datasets =
                raw.datasets().stream()
                        .filter(dataset -> accessibleDatasetIds.contains(dataset.datasetId()))
                        .toList();
        Set<String> visibleDatasetIds =
                datasets.stream()
                        .map(SemanticCatalog.Dataset::datasetId)
                        .collect(Collectors.toUnmodifiableSet());
        List<SemanticCatalog.Field> fields =
                raw.fields().stream()
                        .filter(field -> visibleDatasetIds.contains(field.datasetId()))
                        .filter(field -> hasClearance(subject, field.classification()))
                        .toList();

        Set<String> visibleAssetIds = new HashSet<>();
        visibleAssetIds.add("domain:" + domain.domainId());
        metrics.stream().map(SemanticCatalog.Metric::metricId).forEach(visibleAssetIds::add);
        dimensions.stream()
                .map(SemanticCatalog.Dimension::dimensionId)
                .forEach(visibleAssetIds::add);
        Set<String> enumSetIds =
                dimensions.stream()
                        .map(SemanticCatalog.Dimension::enumSetId)
                        .filter(java.util.Objects::nonNull)
                        .collect(Collectors.toUnmodifiableSet());

        SemanticCatalog filtered =
                new SemanticCatalog(
                        raw.contractVersion(),
                        raw.semanticModelVersion(),
                        raw.semanticVersion(),
                        raw.status(),
                        raw.domains(),
                        datasets,
                        fields,
                        metrics,
                        dimensions,
                        raw.enumSets().stream()
                                .filter(enumSet -> enumSetIds.contains(enumSet.enumSetId()))
                                .toList(),
                        raw.terms().stream()
                                .filter(term -> visibleAssetIds.contains(term.assetId()))
                                .toList(),
                        raw.joins().stream()
                                .filter(join -> visibleDatasetIds.contains(join.leftDatasetId()))
                                .filter(join -> visibleDatasetIds.contains(join.rightDatasetId()))
                                .toList());
        return new AuthorizedSemanticCatalog(
                filtered, domainDecision.policyVersion(), domainDecision.dataConstraints());
    }

    private PolicyDecision evaluate(
            SubjectContext subject, RequestContext requestContext, String resource) {
        return policyDecisionPoint.evaluate(
                subject,
                new PolicyTarget(PolicyAction.QUERY, new ResourceName(resource)),
                requestContext);
    }

    private boolean authorizedAsset(
            SubjectContext subject,
            RequestContext requestContext,
            String resource,
            String expectedPolicyVersion) {
        PolicyDecision decision = evaluate(subject, requestContext, resource);
        if (!expectedPolicyVersion.equals(decision.policyVersion())) {
            throw new SemanticCatalogUnavailableException();
        }
        return allowed(decision);
    }

    private static boolean allowed(PolicyDecision decision) {
        return decision.effect() == PolicyDecision.Effect.ALLOW;
    }

    private static SemanticCatalog.Metric filterDimensions(
            SemanticCatalog.Metric metric, Set<String> visibleDimensionIds) {
        return new SemanticCatalog.Metric(
                metric.metricId(),
                metric.domainId(),
                metric.datasetId(),
                metric.displayName(),
                metric.dataType(),
                metric.aggregation(),
                metric.unit(),
                visibleDimensionIds.contains(metric.defaultTimeDimensionId())
                        ? metric.defaultTimeDimensionId()
                        : null,
                metric.availableDimensionIds().stream()
                        .filter(visibleDimensionIds::contains)
                        .toList(),
                metric.requiredDatasetIds(),
                metric.rootFormulaNodeId(),
                metric.formulaNodes(),
                metric.classification());
    }

    private static boolean hasClearance(
            SubjectContext subject, SemanticCatalog.Classification classification) {
        Map<String, String> attributes =
                subject.attributes().stream()
                        .collect(
                                Collectors.toUnmodifiableMap(
                                        SubjectContext.SubjectAttribute::name,
                                        SubjectContext.SubjectAttribute::value,
                                        (left, right) -> left));
        return clearanceRank(attributes.get("data_clearance"))
                >= clearanceRank(classification.name());
    }

    private static int clearanceRank(String value) {
        if (value == null) {
            return Integer.MIN_VALUE;
        }
        return switch (value) {
            case "PUBLIC" -> 0;
            case "INTERNAL" -> 1;
            case "CONFIDENTIAL" -> 2;
            case "RESTRICTED" -> 3;
            default -> Integer.MIN_VALUE;
        };
    }
}
