package com.huaweidb.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.huaweidb.api.error.ApiException;
import com.huaweidb.audit.AuditEventStore;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.audit.AuditSearchCriteria;
import com.huaweidb.contracts.v1.AuditEventPage;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.policy.PolicyDecisionPoint;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuditQueryApplicationServiceTests {

    private PolicyDecisionPoint policyDecisionPoint;
    private AuditEventStore eventStore;
    private AuditRecorder auditRecorder;
    private AuditQueryApplicationService service;
    private SubjectContext subject;
    private RequestContext requestContext;
    private AuditSearchCriteria criteria;

    @BeforeEach
    void setUp() {
        policyDecisionPoint = mock(PolicyDecisionPoint.class);
        eventStore = mock(AuditEventStore.class);
        auditRecorder = mock(AuditRecorder.class);
        service = new AuditQueryApplicationService(policyDecisionPoint, eventStore, auditRecorder);
        subject =
                new SubjectContext(
                        ContractVersions.V1,
                        "usr-data-admin",
                        SubjectContext.SubjectType.USER,
                        "org-governance",
                        List.of("DATA_ADMIN"),
                        List.of(),
                        1L);
        requestContext =
                new RequestContext(
                        ContractVersions.V1,
                        "request-audit-1",
                        "0123456789abcdef0123456789abcdef",
                        RequestContext.Caller.AUTHENTICATED_USER,
                        "zh-CN",
                        Instant.parse("2026-07-29T00:00:00Z"),
                        null);
        criteria = new AuditSearchCriteria(null, null, null, null, null, null, null, 50);
    }

    @Test
    void deniesBeforeReadingAuditStorage() {
        when(policyDecisionPoint.evaluate(same(subject), any(), same(requestContext)))
                .thenReturn(decision(PolicyDecision.Effect.DENY));

        assertThatThrownBy(() -> service.search(criteria, subject, requestContext))
                .isInstanceOf(ApiException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AUTHORIZATION_DENIED);
        verifyNoInteractions(eventStore);
    }

    @Test
    void readsAndAuditsOnlyAfterPdpAllow() {
        AuditEventPage page = new AuditEventPage(ContractVersions.V1, List.of(), null);
        when(policyDecisionPoint.evaluate(same(subject), any(), same(requestContext)))
                .thenReturn(decision(PolicyDecision.Effect.ALLOW));
        when(eventStore.search(criteria)).thenReturn(page);

        assertThat(service.search(criteria, subject, requestContext)).isSameAs(page);

        verify(eventStore).search(criteria);
        verify(auditRecorder).record(any());
    }

    private PolicyDecision decision(PolicyDecision.Effect effect) {
        return new PolicyDecision(
                ContractVersions.V1,
                "decision-audit-1",
                effect,
                subject.subjectId(),
                "local-v3",
                List.of(effect == PolicyDecision.Effect.ALLOW ? "ALLOW_RBAC" : "DENY_RBAC_DEFAULT"),
                List.of(),
                null);
    }
}
