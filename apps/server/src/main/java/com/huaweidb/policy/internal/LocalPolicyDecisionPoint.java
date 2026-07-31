package com.huaweidb.policy.internal;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LocalPolicyDecisionPoint implements PolicyDecisionPoint {

    private final PolicySetRepository policySetRepository;
    private final RoleGrantRepository roleGrantRepository;
    private final AttributeRuleRepository attributeRuleRepository;
    private final PolicyConstraintRepository constraintRepository;
    private final AuditRecorder auditRecorder;
    private final HuaweiDbProperties.PolicySettings settings;
    private final Cache<PolicyCacheKey, PolicyEvaluationOutcome> cache;

    LocalPolicyDecisionPoint(
            PolicySetRepository policySetRepository,
            RoleGrantRepository roleGrantRepository,
            AttributeRuleRepository attributeRuleRepository,
            PolicyConstraintRepository constraintRepository,
            AuditRecorder auditRecorder,
            HuaweiDbProperties properties) {
        this.policySetRepository = policySetRepository;
        this.roleGrantRepository = roleGrantRepository;
        this.attributeRuleRepository = attributeRuleRepository;
        this.constraintRepository = constraintRepository;
        this.auditRecorder = auditRecorder;
        this.settings = properties.policy();
        this.cache =
                Caffeine.newBuilder()
                        .maximumSize(settings.cacheMaximumSize())
                        .expireAfterWrite(settings.cacheTtl())
                        .recordStats()
                        .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PolicyDecision evaluate(
            SubjectContext subject, PolicyTarget target, RequestContext requestContext) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(requestContext, "requestContext");
        PolicySetEntity policySet =
                policySetRepository
                        .findByPolicyCodeAndActiveTrue(settings.activeSetCode())
                        .orElse(null);
        if (policySet == null) {
            PolicyDecision decision =
                    decision(
                            subject,
                            "unavailable",
                            PolicyEvaluationOutcome.deny("DENY_POLICY_SET_UNAVAILABLE"));
            audit(decision, target, false);
            return decision;
        }

        PolicyCacheKey key = cacheKey(subject, target, policySet.policyVersion());
        PolicyEvaluationOutcome outcome = cache.getIfPresent(key);
        boolean cacheHit = outcome != null;
        if (outcome == null) {
            outcome = evaluateUncached(subject, target, policySet);
            cache.put(key, outcome);
        }
        PolicyDecision decision = decision(subject, policySet.policyVersion(), outcome);
        audit(decision, target, cacheHit);
        return decision;
    }

    @Override
    public void invalidateSubject(String subjectId) {
        cache.asMap().keySet().removeIf(key -> key.subjectId().equals(subjectId));
    }

    @Override
    public void invalidateAll() {
        cache.invalidateAll();
    }

    long cacheHitCount() {
        return cache.stats().hitCount();
    }

    long cacheEntryCount() {
        return cache.estimatedSize();
    }

    private PolicyEvaluationOutcome evaluateUncached(
            SubjectContext subject, PolicyTarget target, PolicySetEntity policySet) {
        List<RoleGrantEntity> grants =
                roleGrantRepository.findByPolicySetIdAndRoleCodeIn(
                        policySet.policySetId(), subject.roles());
        List<AttributeRuleEntity> rules =
                attributeRuleRepository.findByPolicySetIdAndRoleCodeIn(
                        policySet.policySetId(), subject.roles());
        Map<String, String> attributes = attributes(subject);

        AuthorizationResult authorization =
                authorize(target.action(), target, grants, rules, attributes);
        if (!authorization.allowed()) {
            return PolicyEvaluationOutcome.deny(authorization.reasonCode());
        }

        List<PolicyConstraintEntity> constraints =
                constraintRepository
                        .findByPolicySetIdAndRoleCodeIn(policySet.policySetId(), subject.roles())
                        .stream()
                        .filter(
                                constraint ->
                                        actionMatches(constraint.actionCode(), target.action()))
                        .filter(
                                constraint ->
                                        resourceMatches(
                                                constraint.resourcePattern(),
                                                target.resource().value()))
                        .toList();
        boolean exportAllowed =
                authorize(PolicyAction.EXPORT, target, grants, rules, attributes).allowed();
        boolean shareAllowed =
                authorize(PolicyAction.SHARE, target, grants, rules, attributes).allowed();
        try {
            PolicyDecision.DataConstraints dataConstraints =
                    PolicyConstraintMerger.merge(
                            target.resource(),
                            attributes,
                            constraints,
                            exportAllowed,
                            shareAllowed);
            List<String> reasons = new ArrayList<>();
            reasons.add("ALLOW_RBAC");
            if (!rules.isEmpty()) {
                reasons.add("ALLOW_ABAC");
            }
            if (!constraints.isEmpty()) {
                reasons.add("ALLOW_WITH_DATA_CONSTRAINTS");
            }
            return new PolicyEvaluationOutcome(
                    PolicyDecision.Effect.ALLOW, reasons, dataConstraints);
        } catch (PolicyConstraintMerger.InvalidPolicyConstraintException exception) {
            return PolicyEvaluationOutcome.deny("DENY_INVALID_POLICY_CONSTRAINT");
        }
    }

    private static AuthorizationResult authorize(
            PolicyAction action,
            PolicyTarget target,
            List<RoleGrantEntity> grants,
            List<AttributeRuleEntity> rules,
            Map<String, String> attributes) {
        List<RoleGrantEntity> applicableGrants =
                grants.stream()
                        .filter(grant -> grant.actionCode().equals(action.name()))
                        .filter(
                                grant ->
                                        resourceMatches(
                                                grant.resourcePattern(), target.resource().value()))
                        .toList();
        if (applicableGrants.stream().anyMatch(grant -> "DENY".equals(grant.effect()))) {
            return new AuthorizationResult(false, "DENY_RBAC_EXPLICIT");
        }
        if (applicableGrants.stream().noneMatch(grant -> "ALLOW".equals(grant.effect()))) {
            return new AuthorizationResult(false, "DENY_RBAC_DEFAULT");
        }

        List<AttributeRuleEntity> applicableRules =
                rules.stream()
                        .filter(rule -> actionMatches(rule.actionCode(), action))
                        .filter(
                                rule ->
                                        resourceMatches(
                                                rule.resourcePattern(), target.resource().value()))
                        .toList();
        for (AttributeRuleEntity rule : applicableRules) {
            boolean matches = conditionMatches(rule, attributes.get(rule.attributeName()));
            if ("DENY".equals(rule.effect()) && matches) {
                return new AuthorizationResult(false, "DENY_ABAC_EXPLICIT");
            }
            if ("ALLOW".equals(rule.effect()) && !matches) {
                return new AuthorizationResult(false, "DENY_ABAC_CONDITION");
            }
        }
        return new AuthorizationResult(true, "ALLOW");
    }

    private static boolean conditionMatches(AttributeRuleEntity rule, String actualValue) {
        if (actualValue == null) {
            return false;
        }
        return switch (rule.conditionOperator()) {
            case "EQUALS" -> actualValue.equals(rule.comparisonValue());
            case "CLEARANCE_AT_LEAST" -> clearanceAtLeast(actualValue, rule.comparisonValue());
            default -> false;
        };
    }

    private static int clearanceRank(String value) {
        return switch (value) {
            case "PUBLIC" -> 0;
            case "INTERNAL" -> 1;
            case "CONFIDENTIAL" -> 2;
            case "RESTRICTED" -> 3;
            default -> Integer.MIN_VALUE;
        };
    }

    private static boolean clearanceAtLeast(String actualValue, String requiredValue) {
        int actualRank = clearanceRank(actualValue);
        int requiredRank = clearanceRank(requiredValue);
        return actualRank >= 0 && requiredRank >= 0 && actualRank >= requiredRank;
    }

    private static boolean actionMatches(String configuredAction, PolicyAction requestedAction) {
        return "ANY".equals(configuredAction) || requestedAction.name().equals(configuredAction);
    }

    private static boolean resourceMatches(String pattern, String resource) {
        if (pattern.equals(resource)) {
            return true;
        }
        int separator = pattern.indexOf(':');
        return separator > 0
                && pattern.endsWith(":*")
                && pattern.indexOf('*') == pattern.length() - 1
                && resource.startsWith(pattern.substring(0, separator + 1));
    }

    private static Map<String, String> attributes(SubjectContext subject) {
        Map<String, String> attributes = new LinkedHashMap<>();
        subject.attributes().stream()
                .sorted(Comparator.comparing(SubjectContext.SubjectAttribute::name))
                .forEach(
                        attribute -> {
                            if (attributes.put(attribute.name(), attribute.value()) != null) {
                                throw new IllegalArgumentException(
                                        "Duplicate subject attribute names are forbidden");
                            }
                        });
        return Map.copyOf(attributes);
    }

    private static PolicyCacheKey cacheKey(
            SubjectContext subject, PolicyTarget target, String policyVersion) {
        String roles =
                subject.roles().stream().sorted().reduce("", (left, right) -> left + "|" + right);
        String attributes =
                subject.attributes().stream()
                        .sorted(
                                Comparator.comparing(SubjectContext.SubjectAttribute::name)
                                        .thenComparing(SubjectContext.SubjectAttribute::value))
                        .map(attribute -> attribute.name() + "=" + attribute.value())
                        .reduce("", (left, right) -> left + "|" + right);
        long authorizationVersion =
                subject.authorizationVersion() == null ? 0 : subject.authorizationVersion();
        return new PolicyCacheKey(
                subject.subjectId(),
                authorizationVersion,
                subject.organizationId(),
                roles,
                attributes,
                policyVersion,
                target.action(),
                target.resource().value());
    }

    private static PolicyDecision decision(
            SubjectContext subject, String policyVersion, PolicyEvaluationOutcome outcome) {
        return new PolicyDecision(
                ContractVersions.V1,
                UUID.randomUUID().toString(),
                outcome.effect(),
                subject.subjectId(),
                policyVersion,
                outcome.reasonCodes(),
                List.of(),
                outcome.dataConstraints());
    }

    private void audit(PolicyDecision decision, PolicyTarget target, boolean cacheHit) {
        PolicyDecision.DataConstraints constraints = decision.dataConstraints();
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.AUTHORIZATION,
                        decision.subjectId(),
                        decision.effect() == PolicyDecision.Effect.ALLOW
                                ? AuditEvent.Outcome.SUCCESS
                                : AuditEvent.Outcome.DENIED,
                        target.resource().type(),
                        target.resource().value(),
                        List.of(
                                new AuditEvent.AuditAttribute("decision_id", decision.decisionId()),
                                new AuditEvent.AuditAttribute(
                                        "reason_code", decision.reasonCodes().getFirst()),
                                new AuditEvent.AuditAttribute(
                                        "policy_version", decision.policyVersion()),
                                new AuditEvent.AuditAttribute("action", target.action().name()),
                                new AuditEvent.AuditAttribute(
                                        "row_filter_count",
                                        Integer.toString(constraints.rowFilters().size())),
                                new AuditEvent.AuditAttribute(
                                        "column_mask_count",
                                        Integer.toString(constraints.columnMasks().size())),
                                new AuditEvent.AuditAttribute(
                                        "cache_hit", Boolean.toString(cacheHit)))));
    }

    private record AuthorizationResult(boolean allowed, String reasonCode) {}

    private record PolicyCacheKey(
            String subjectId,
            long authorizationVersion,
            String organizationId,
            String roles,
            String attributes,
            String policyVersion,
            PolicyAction action,
            String resource) {}
}
