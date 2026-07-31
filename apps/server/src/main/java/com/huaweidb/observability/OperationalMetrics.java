package com.huaweidb.observability;

import com.huaweidb.audit.AuditRecord;

public interface OperationalMetrics {

    void auditPersisted(AuditRecord record);

    void auditFailed(AuditRecord record);

    void auditRetentionDeleted(long count);
}
