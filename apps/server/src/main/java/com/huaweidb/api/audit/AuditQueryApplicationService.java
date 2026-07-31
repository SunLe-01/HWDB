package com.huaweidb.api.audit;

import com.huaweidb.api.error.ApiException;
import com.huaweidb.audit.AuditEventStore;
import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.audit.AuditSearchCriteria;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.AuditEventPage;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.policy.PolicyAction;
import com.huaweidb.policy.PolicyDecisionPoint;
import com.huaweidb.policy.PolicyTarget;
import com.huaweidb.policy.ResourceName;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class AuditQueryApplicationService {

    private static final PolicyTarget AUDIT_TARGET =
            new PolicyTarget(PolicyAction.AUDIT, new ResourceName("domain:governance"));

    private final PolicyDecisionPoint policyDecisionPoint;
    private final AuditEventStore eventStore;
    private final AuditRecorder auditRecorder;

    AuditQueryApplicationService(
            PolicyDecisionPoint policyDecisionPoint,
            AuditEventStore eventStore,
            AuditRecorder auditRecorder) {
        this.policyDecisionPoint = policyDecisionPoint;
        this.eventStore = eventStore;
        this.auditRecorder = auditRecorder;
    }

    AuditEventPage search(
            AuditSearchCriteria criteria, SubjectContext subject, RequestContext requestContext) {
        PolicyDecision decision =
                policyDecisionPoint.evaluate(subject, AUDIT_TARGET, requestContext);
        if (decision.effect() != PolicyDecision.Effect.ALLOW) {
            throw new ApiException(ErrorCode.AUTHORIZATION_DENIED);
        }
        AuditEventPage page = eventStore.search(criteria);
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.RESULT_ACCESS,
                        subject.subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "audit_events",
                        criteria.requestId() == null ? "search" : criteria.requestId(),
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "returned_count", Integer.toString(page.events().size())),
                                new AuditEvent.AuditAttribute(
                                        "page_size", Integer.toString(criteria.pageSize())),
                                new AuditEvent.AuditAttribute(
                                        "filter_count", Integer.toString(filterCount(criteria))))));
        return page;
    }

    private static int filterCount(AuditSearchCriteria criteria) {
        int count = 0;
        count += criteria.requestId() == null ? 0 : 1;
        count += criteria.actorId() == null ? 0 : 1;
        count += criteria.eventType() == null ? 0 : 1;
        count += criteria.outcome() == null ? 0 : 1;
        count += criteria.occurredAfter() == null ? 0 : 1;
        count += criteria.occurredBefore() == null ? 0 : 1;
        return count;
    }
}
