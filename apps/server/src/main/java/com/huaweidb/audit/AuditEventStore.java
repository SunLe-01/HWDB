package com.huaweidb.audit;

import com.huaweidb.contracts.v1.AuditEventPage;
import java.time.Instant;

public interface AuditEventStore {

    AuditEventPage search(AuditSearchCriteria criteria);

    long deleteBefore(Instant cutoff);
}
