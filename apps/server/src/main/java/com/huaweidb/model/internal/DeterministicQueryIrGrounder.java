package com.huaweidb.model.internal;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.schema.AuthorizedSchemaContext;
import java.util.List;

final class DeterministicQueryIrGrounder {

    private DeterministicQueryIrGrounder() {
        throw new UnsupportedOperationException("Utility class");
    }

    static QueryIr ground(QueryIr candidate, AuthorizedSchemaContext schema) {
        QueryIr metricGrounded = groundMetricAmbiguity(candidate, schema);
        int authorizedLimit =
                Math.toIntExact(Math.min((long) metricGrounded.limit(), schema.maximumRows()));
        if (authorizedLimit == metricGrounded.limit()) {
            return metricGrounded;
        }
        return copy(
                metricGrounded,
                metricGrounded.metricIds(),
                authorizedLimit,
                metricGrounded.clarificationState(),
                metricGrounded.ambiguities());
    }

    private static QueryIr groundMetricAmbiguity(
            QueryIr candidate, AuthorizedSchemaContext schema) {
        List<QueryIr.Ambiguity> remainingAmbiguities =
                candidate.ambiguities().stream()
                        .filter(ambiguity -> ambiguity.type() != QueryIr.AmbiguityType.METRIC)
                        .toList();
        if (remainingAmbiguities.size() == candidate.ambiguities().size()) {
            return candidate;
        }

        List<String> exactMetricIds =
                schema.chunks().stream()
                        .filter(chunk -> "METRIC".equals(chunk.assetType()))
                        .filter(
                                chunk ->
                                        chunk.reasons().contains("EXACT_ASSET_ID")
                                                || chunk.reasons().contains("SEMANTIC_TERM"))
                        .map(chunk -> chunk.assetKey())
                        .distinct()
                        .sorted()
                        .toList();
        if (exactMetricIds.size() != 1) {
            return candidate;
        }

        QueryIr.ClarificationState state =
                remainingAmbiguities.isEmpty()
                        ? QueryIr.ClarificationState.READY
                        : QueryIr.ClarificationState.REQUIRED;
        return copy(candidate, exactMetricIds, candidate.limit(), state, remainingAmbiguities);
    }

    private static QueryIr copy(
            QueryIr candidate,
            List<String> metricIds,
            int limit,
            QueryIr.ClarificationState state,
            List<QueryIr.Ambiguity> ambiguities) {
        return new QueryIr(
                candidate.contractVersion(),
                candidate.irVersion(),
                candidate.queryId(),
                candidate.semanticModelVersion(),
                metricIds,
                candidate.dimensionIds(),
                candidate.filters(),
                limit,
                candidate.domainIds(),
                candidate.timeRange(),
                candidate.comparison(),
                candidate.sorts(),
                candidate.topN(),
                candidate.confidence(),
                state,
                ambiguities);
    }
}
