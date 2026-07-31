package com.huaweidb.api.audit;

import com.huaweidb.api.error.ApiException;
import com.huaweidb.audit.AuditSearchCriteria;
import com.huaweidb.contracts.v1.AuditEvent;
import com.huaweidb.contracts.v1.AuditEventPage;
import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.requestcontext.RequestContextAccessor;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit/events")
public class AuditQueryController {

    private final AuditQueryApplicationService applicationService;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    AuditQueryController(
            AuditQueryApplicationService applicationService,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.applicationService = applicationService;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @GetMapping
    public ResponseEntity<AuditEventPage> search(
            @RequestParam(name = "request_id", required = false) String requestId,
            @RequestParam(name = "actor_id", required = false) String actorId,
            @RequestParam(name = "event_type", required = false) AuditEvent.EventType eventType,
            @RequestParam(required = false) AuditEvent.Outcome outcome,
            @RequestParam(name = "occurred_after", required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant occurredAfter,
            @RequestParam(name = "occurred_before", required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                    Instant occurredBefore,
            @RequestParam(required = false) String cursor,
            @RequestParam(name = "page_size", defaultValue = "50") int pageSize) {
        try {
            AuditEventPage page =
                    applicationService.search(
                            new AuditSearchCriteria(
                                    requestId,
                                    actorId,
                                    eventType,
                                    outcome,
                                    occurredAfter,
                                    occurredBefore,
                                    cursor,
                                    pageSize),
                            subjectContextAccessor.requireCurrent(),
                            requestContextAccessor.requireCurrent());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
    }
}
