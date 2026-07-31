package com.huaweidb.api.semantic;

import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SemanticCatalog;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.semantic.SemanticCatalogService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/semantic")
public class SemanticCatalogController {

    private final SemanticCatalogService semanticCatalogService;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    public SemanticCatalogController(
            SemanticCatalogService semanticCatalogService,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.semanticCatalogService = semanticCatalogService;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @GetMapping("/catalog")
    public ResponseEntity<SemanticCatalog> catalog(
            @RequestParam @NotBlank @Size(max = 64) String version) {
        SubjectContext subject = subjectContextAccessor.requireCurrent();
        RequestContext requestContext = requestContextAccessor.requireCurrent();
        SemanticCatalog catalog =
                semanticCatalogService
                        .loadAuthorizedCatalog(version, subject, requestContext)
                        .catalog();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog);
    }
}
