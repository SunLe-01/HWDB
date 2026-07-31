package com.huaweidb.audit.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.huaweidb.audit.AuditRecord;
import com.huaweidb.contracts.v1.AuditEvent;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class JdbcAuditRecorderTests {

    @Test
    void alwaysProvidesTheCompleteLowCardinalityTagSet() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ObservationRegistry observationRegistry = ObservationRegistry.create();
        observationRegistry
                .observationConfig()
                .observationHandler(new DefaultMeterObservationHandler(meterRegistry));
        AuditRecord record =
                new AuditRecord(
                        AuditEvent.EventType.AUTHENTICATION,
                        "subject-1",
                        AuditEvent.Outcome.SUCCESS,
                        "identity",
                        "subject-1",
                        List.of());

        Observation observation = JdbcAuditRecorder.startObservation(record, observationRegistry);
        observation.stop();

        assertThat(
                        meterRegistry
                                .get("huaweidb.audit.write")
                                .tags(
                                        "event.type",
                                        "AUTHENTICATION",
                                        "module.key",
                                        "none",
                                        "outcome",
                                        "SUCCESS")
                                .timer()
                                .count())
                .isEqualTo(1);
    }
}
