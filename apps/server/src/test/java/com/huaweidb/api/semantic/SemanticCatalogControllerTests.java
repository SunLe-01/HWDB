package com.huaweidb.api.semantic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.semantic.AuthorizedSemanticCatalog;
import com.huaweidb.semantic.SemanticCatalogService;
import io.opentelemetry.context.Scope;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class SemanticCatalogControllerTests {

    @Test
    void returnsTheAuthorizedCatalogWithNoStoreCaching() {
        SemanticCatalogService catalogService = mock(SemanticCatalogService.class);
        SubjectContextAccessor subjectContextAccessor = mock(SubjectContextAccessor.class);
        RequestContextAccessor requestContextAccessor = new RequestContextAccessor();
        SubjectContext subject = subject();
        RequestContext request = request();
        when(subjectContextAccessor.requireCurrent()).thenReturn(subject);
        when(catalogService.loadAuthorizedCatalog(
                        any(String.class), same(subject), any(RequestContext.class)))
                .thenReturn(authorizedCatalog());
        SemanticCatalogController controller =
                new SemanticCatalogController(
                        catalogService, subjectContextAccessor, requestContextAccessor);

        try (Scope ignored = requestContextAccessor.bind(request)) {
            ResponseEntity<SemanticCatalog> response = controller.catalog("retail-sales-v1");

            assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(response.getBody().semanticModelVersion()).isEqualTo("retail-sales-v1");
        }

        verify(catalogService).loadAuthorizedCatalog("retail-sales-v1", subject, request);
    }

    private static AuthorizedSemanticCatalog authorizedCatalog() {
        SemanticCatalog catalog =
                new SemanticCatalog(
                        ContractVersions.V1,
                        "retail-sales-v1",
                        "1.0.0",
                        SemanticCatalog.PublicationStatus.PUBLISHED,
                        List.of(
                                new SemanticCatalog.Domain(
                                        "retail_sales",
                                        "Retail Sales",
                                        SemanticCatalog.Classification.INTERNAL,
                                        "owner")),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        return new AuthorizedSemanticCatalog(
                catalog,
                "local-v2",
                new PolicyDecision.DataConstraints(
                        List.of("retail_sales"),
                        List.of("domain:retail_sales"),
                        List.of(),
                        List.of(),
                        100L,
                        1000L,
                        false,
                        false));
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
                "semantic-controller-request",
                "0123456789abcdef0123456789abcdef",
                RequestContext.Caller.TEST,
                "zh-CN",
                Instant.parse("2026-07-28T00:00:00Z"),
                null);
    }
}
