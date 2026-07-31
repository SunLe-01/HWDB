package com.huaweidb.queryproxy.execution;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.queryproxy.api.QueryProxyException;
import com.huaweidb.queryproxy.testing.QueryProxyFixtures;
import com.huaweidb.queryproxy.verification.VerifiedQuery;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class QueryAdmissionControllerTests {

    @Test
    void limitsRateBySubjectDomainAndQueryFingerprint() {
        QueryAdmissionController controller =
                new QueryAdmissionController(
                        QueryProxyFixtures.properties(1, 2),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        VerifiedQuery query = verified();

        controller.acquire(query).close();

        assertThatThrownBy(() -> controller.acquire(query))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_RATE_LIMITED);
    }

    @Test
    void limitsConcurrentExecutionPerSubjectAndReleasesPermit() {
        QueryAdmissionController controller =
                new QueryAdmissionController(
                        QueryProxyFixtures.properties(10, 1),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        VerifiedQuery query = verified();
        QueryAdmissionController.Permit permit = controller.acquire(query);

        assertThatThrownBy(() -> controller.acquire(query)).isInstanceOf(QueryProxyException.class);
        permit.close();
        controller.acquire(query).close();
    }

    @Test
    void limitsEstimatedCostPerSubjectAndEngineWindow() {
        QueryAdmissionController controller =
                new QueryAdmissionController(
                        QueryProxyFixtures.properties(10, 2, 150_000),
                        Clock.fixed(QueryProxyFixtures.NOW, ZoneOffset.UTC));
        VerifiedQuery query = verified();

        controller.acquireExecutionCost(query);

        assertThatThrownBy(() -> controller.acquireExecutionCost(query))
                .isInstanceOf(QueryProxyException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.QUERY_COST_LIMIT_EXCEEDED);
    }

    private static VerifiedQuery verified() {
        var request = QueryProxyFixtures.approvedRequest();
        return new VerifiedQuery(request, request.sql(), request.astHash());
    }
}
