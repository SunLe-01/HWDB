package com.huaweidb.audit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuditSearchCriteriaTests {

    @Test
    void acceptsBoundedFiltersAndRejectsMalformedRangesAndCursors() {
        assertThatCode(
                        () ->
                                new AuditSearchCriteria(
                                        "request-1",
                                        "usr-data-admin",
                                        null,
                                        null,
                                        Instant.parse("2026-01-01T00:00:00Z"),
                                        Instant.parse("2026-02-01T00:00:00Z"),
                                        null,
                                        100))
                .doesNotThrowAnyException();
        assertThatThrownBy(
                        () ->
                                new AuditSearchCriteria(
                                        "request 1", null, null, null, null, null, null, 50))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new AuditSearchCriteria(
                                        null,
                                        null,
                                        null,
                                        null,
                                        Instant.parse("2026-02-01T00:00:00Z"),
                                        Instant.parse("2026-01-01T00:00:00Z"),
                                        null,
                                        50))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> new AuditSearchCriteria(null, null, null, null, null, null, " ", 50))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                new AuditSearchCriteria(
                                        null, null, null, null, null, null, null, 101))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
