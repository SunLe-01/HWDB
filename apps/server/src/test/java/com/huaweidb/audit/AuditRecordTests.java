package com.huaweidb.audit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.AuditEvent;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuditRecordTests {

    @Test
    void rejectsSensitiveDuplicateAndControlCharacterAttributes() {
        assertThatThrownBy(() -> record("access_token", "forbidden"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> record("reason_code", "line-1\nline-2"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new AuditRecord(
                                        AuditEvent.EventType.AUTHORIZATION,
                                        "subject-1",
                                        AuditEvent.Outcome.SUCCESS,
                                        "policy",
                                        "decision-1",
                                        List.of(
                                                new AuditEvent.AuditAttribute(
                                                        "reason_code", "ALLOW"),
                                                new AuditEvent.AuditAttribute(
                                                        "reason_code", "ALLOW_AGAIN"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AuditRecord record(String name, String value) {
        return new AuditRecord(
                AuditEvent.EventType.AUTHORIZATION,
                "subject-1",
                AuditEvent.Outcome.SUCCESS,
                "policy",
                "decision-1",
                List.of(new AuditEvent.AuditAttribute(name, value)));
    }
}
