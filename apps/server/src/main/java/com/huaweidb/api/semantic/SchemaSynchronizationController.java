package com.huaweidb.api.semantic;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SchemaSynchronizationResponse;
import com.huaweidb.identity.SubjectContextAccessor;
import com.huaweidb.requestcontext.RequestContextAccessor;
import com.huaweidb.schema.SchemaSynchronizationResult;
import com.huaweidb.schema.SchemaSynchronizationService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/schema")
public class SchemaSynchronizationController {

    private final SchemaSynchronizationService synchronizationService;
    private final SubjectContextAccessor subjectContextAccessor;
    private final RequestContextAccessor requestContextAccessor;

    public SchemaSynchronizationController(
            SchemaSynchronizationService synchronizationService,
            SubjectContextAccessor subjectContextAccessor,
            RequestContextAccessor requestContextAccessor) {
        this.synchronizationService = synchronizationService;
        this.subjectContextAccessor = subjectContextAccessor;
        this.requestContextAccessor = requestContextAccessor;
    }

    @PostMapping("/synchronize")
    public ResponseEntity<SchemaSynchronizationResponse> synchronize(
            @RequestParam @NotBlank @Size(max = 64) String version) {
        SchemaSynchronizationResult result =
                synchronizationService.synchronize(
                        version,
                        subjectContextAccessor.requireCurrent(),
                        requestContextAccessor.requireCurrent());
        SchemaSynchronizationResponse response =
                new SchemaSynchronizationResponse(
                        ContractVersions.V1,
                        result.dataSourceId(),
                        result.snapshotFingerprint(),
                        result.semanticModelVersion(),
                        SchemaSynchronizationResponse.Status.valueOf(result.status().name()),
                        result.tableCount(),
                        result.columnCount(),
                        result.synchronizedAt());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
