package com.huaweidb.api.queryir;

import com.huaweidb.contracts.v1.QueryIr;
import com.huaweidb.contracts.v1.QueryValidationResult;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.queryir.QueryIrValidator;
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
public class QueryIrController {

    private final QueryIrValidator queryIrValidator;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    public QueryIrController(
            QueryIrValidator queryIrValidator,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.queryIrValidator = queryIrValidator;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @PostMapping("/validate")
    public ResponseEntity<QueryValidationResult> validate(@Valid @RequestBody QueryIr candidate) {
        SubjectContext subject = subjectContextAccessor.requireCurrent();
        RequestContext requestContext = requestContextAccessor.requireCurrent();
        QueryValidationResult result =
                queryIrValidator.validate(candidate, subject, requestContext);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
