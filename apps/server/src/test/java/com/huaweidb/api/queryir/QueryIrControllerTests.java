package com.huaweidb.api.queryir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.queryir.QueryIrValidator;
import com.huaweidb.requestcontext.RequestContextAccessor;
import io.opentelemetry.context.Scope;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class QueryIrControllerTests {

    @Test
    void validatesTheCandidateUsingRequestAndSubjectContexts() {
        QueryIrValidator validator = mock(QueryIrValidator.class);
        SubjectContextAccessor subjectContextAccessor = mock(SubjectContextAccessor.class);
        RequestContextAccessor requestContextAccessor = new RequestContextAccessor();
        SubjectContext subject = subject();
        RequestContext request = request();
        QueryIr candidate = candidate();
        QueryValidationResult result = result(candidate);
        when(subjectContextAccessor.requireCurrent()).thenReturn(subject);
        when(validator.validate(same(candidate), same(subject), any(RequestContext.class)))
                .thenReturn(result);
        QueryIrController controller =
                new QueryIrController(validator, subjectContextAccessor, requestContextAccessor);

        try (Scope ignored = requestContextAccessor.bind(request)) {
            ResponseEntity<QueryValidationResult> response = controller.validate(candidate);

            assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(response.getBody()).isSameAs(result);
        }

        verify(validator).validate(candidate, subject, request);
    }

    private static QueryIr candidate() {
        return new QueryIr(
                ContractVersions.V1,
                ContractVersions.V1,
                "query-id",
                "retail-sales-v1",
                List.of("metric:sales_amount"),
                List.of(),
                List.of(),
                100);
    }

    private static QueryValidationResult result(QueryIr candidate) {
        return new QueryValidationResult(
                ContractVersions.V1,
                QueryValidationResult.Status.VALID,
                candidate,
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                null,
                List.of(),
                "retail-sales-v1",
                "local-v2");
    }

    private static SubjectContext subject() {
        return new SubjectContext(
                ContractVersions.V1,
                "subject",
                SubjectContext.SubjectType.USER,
                "organization",
                List.of("ANALYST"),
                List.of(),
                1L);
    }

    private static RequestContext request() {
        return new RequestContext(
                ContractVersions.V1,
                "query-ir-controller-request",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                Instant.parse("2026-07-28T00:00:00Z"),
                null);
    }
}
