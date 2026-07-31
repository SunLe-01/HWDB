package com.huaweidb.api.identity;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.audit.AuditRecorder;
import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.EnterpriseIdentityRevocationRequest;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.identity.oidc.EnterpriseTokenRevocationRegistry;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EnterpriseIdentityRevocationController {

    private final EnterpriseTokenRevocationRegistry revocations;
    private final SubjectContextAccessor subjectContextAccessor;
    private final AuditRecorder auditRecorder;
    private final String subjectPrefix;

    public EnterpriseIdentityRevocationController(
            EnterpriseTokenRevocationRegistry revocations,
            SubjectContextAccessor subjectContextAccessor,
            AuditRecorder auditRecorder,
            HuaweiDbProperties properties) {
        this.revocations = revocations;
        this.subjectContextAccessor = subjectContextAccessor;
        this.auditRecorder = auditRecorder;
        subjectPrefix = properties.identity().oidc().subjectPrefix();
    }

    @PostMapping("/api/v1/identity/revocations")
    public ResponseEntity<Void> revoke(
            @Valid @RequestBody EnterpriseIdentityRevocationRequest request) {
        SubjectContext actor = subjectContextAccessor.requireCurrent();
        String subjectId = subjectPrefix + request.externalSubjectId();
        if (request.tokenId() != null) {
            revocations.revokeToken(request.tokenId(), request.tokenExpiresAt());
        }
        if (request.minimumTokenVersion() != null) {
            revocations.requireMinimumTokenVersion(subjectId, request.minimumTokenVersion());
        }
        auditRecorder.record(
                new AuditRecord(
                        AuditEvent.EventType.AUTHENTICATION,
                        actor.subjectId(),
                        AuditEvent.Outcome.SUCCESS,
                        "identity_revocation",
                        subjectId,
                        List.of(
                                new AuditEvent.AuditAttribute(
                                        "reason_code", "OIDC_REVOCATION_APPLIED"),
                                new AuditEvent.AuditAttribute(
                                        "token_revoked",
                                        Boolean.toString(request.tokenId() != null)),
                                new AuditEvent.AuditAttribute(
                                        "minimum_token_version",
                                        request.minimumTokenVersion() == null
                                                ? "unchanged"
                                                : request.minimumTokenVersion().toString()))));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
