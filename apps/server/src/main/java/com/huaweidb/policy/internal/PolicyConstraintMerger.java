package com.huaweidb.policy.internal;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.policy.ResourceName;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class PolicyConstraintMerger {

    private static final long DEFAULT_MAX_ROWS = 1_000;
    private static final long DEFAULT_MAX_COST = 100_000;

    private PolicyConstraintMerger() {
        throw new UnsupportedOperationException("Utility class");
    }

    static PolicyDecision.DataConstraints merge(
            ResourceName resource,
            Map<String, String> attributes,
            List<PolicyConstraintEntity> constraints,
            boolean exportAllowed,
            boolean shareAllowed) {
        LinkedHashSet<PolicyDecision.RowFilter> rowFilters = new LinkedHashSet<>();
        Map<String, PolicyDecision.MaskType> masks = new TreeMap<>();
        long maxRows = Long.MAX_VALUE;
        long maxCost = Long.MAX_VALUE;
        boolean effectiveExport = exportAllowed;
        boolean effectiveShare = shareAllowed;

        for (PolicyConstraintEntity constraint : constraints) {
            switch (constraint.constraintType()) {
                case "ROW_FILTER" -> rowFilters.add(rowFilter(constraint, attributes));
                case "COLUMN_MASK" ->
                        masks.merge(
                                required(constraint.fieldId()),
                                maskType(constraint.maskType()),
                                PolicyConstraintMerger::stricterMask);
                case "MAX_ROWS" -> maxRows = Math.min(maxRows, positive(constraint.numericValue()));
                case "MAX_COST" -> maxCost = Math.min(maxCost, positive(constraint.numericValue()));
                case "EXPORT_ALLOWED" ->
                        effectiveExport = effectiveExport && required(constraint.booleanValue());
                case "SHARE_ALLOWED" ->
                        effectiveShare = effectiveShare && required(constraint.booleanValue());
                default -> throw new InvalidPolicyConstraintException();
            }
        }

        List<PolicyDecision.ColumnMask> columnMasks =
                masks.entrySet().stream()
                        .map(
                                entry ->
                                        new PolicyDecision.ColumnMask(
                                                entry.getKey(), entry.getValue()))
                        .toList();
        List<String> allowedDomains =
                "domain".equals(resource.type()) ? List.of(resource.identifier()) : List.of();
        return new PolicyDecision.DataConstraints(
                allowedDomains,
                List.of(resource.value()),
                new ArrayList<>(rowFilters),
                columnMasks,
                maxRows == Long.MAX_VALUE ? DEFAULT_MAX_ROWS : maxRows,
                maxCost == Long.MAX_VALUE ? DEFAULT_MAX_COST : maxCost,
                effectiveExport,
                effectiveShare);
    }

    private static PolicyDecision.RowFilter rowFilter(
            PolicyConstraintEntity constraint, Map<String, String> attributes) {
        String fieldId = required(constraint.fieldId());
        PolicyDecision.FilterOperator operator;
        try {
            operator = PolicyDecision.FilterOperator.valueOf(required(constraint.filterOperator()));
        } catch (IllegalArgumentException exception) {
            throw new InvalidPolicyConstraintException();
        }
        String value =
                switch (required(constraint.valueSource())) {
                    case "LITERAL" -> required(constraint.literalValue());
                    case "SUBJECT_ATTRIBUTE" ->
                            required(attributes.get(required(constraint.sourceAttribute())));
                    default -> throw new InvalidPolicyConstraintException();
                };
        return new PolicyDecision.RowFilter(fieldId, operator, List.of(value));
    }

    private static PolicyDecision.MaskType maskType(String value) {
        try {
            return PolicyDecision.MaskType.valueOf(required(value));
        } catch (IllegalArgumentException exception) {
            throw new InvalidPolicyConstraintException();
        }
    }

    private static PolicyDecision.MaskType stricterMask(
            PolicyDecision.MaskType left, PolicyDecision.MaskType right) {
        Comparator<PolicyDecision.MaskType> strictness =
                Comparator.comparingInt(PolicyConstraintMerger::maskRank);
        return strictness.compare(left, right) >= 0 ? left : right;
    }

    private static int maskRank(PolicyDecision.MaskType type) {
        return switch (type) {
            case LAST4 -> 1;
            case HASH -> 2;
            case REDACT -> 3;
        };
    }

    private static long positive(Long value) {
        if (value == null || value < 1) {
            throw new InvalidPolicyConstraintException();
        }
        return value;
    }

    private static boolean required(Boolean value) {
        if (value == null) {
            throw new InvalidPolicyConstraintException();
        }
        return value;
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidPolicyConstraintException();
        }
        return value;
    }

    static final class InvalidPolicyConstraintException extends RuntimeException {}
}
