package com.huaweidb.api.queryir;

import com.huaweidb.contracts.v1.NaturalLanguageQueryRequest;
import com.huaweidb.contracts.v1.QueryIrGenerationResult;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.model.QueryIrGenerationService;
import com.huaweidb.requestcontext.RequestContextAccessor;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/query-ir")
public class QueryIrGenerationController {

    private final QueryIrGenerationService generationService;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    public QueryIrGenerationController(
            QueryIrGenerationService generationService,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.generationService = generationService;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @PostMapping("/generate")
    public ResponseEntity<QueryIrGenerationResult> generate(
            @Valid @RequestBody NaturalLanguageQueryRequest request) {
        QueryIrGenerationResult result =
                generationService.generate(
                        request,
                        subjectContextAccessor.requireCurrent(),
                        requestContextAccessor.requireCurrent());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
