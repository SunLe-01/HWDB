package com.huaweidb.api;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.StatusResponse;
import com.huaweidb.requestcontext.RequestContextAccessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping
public class StatusController {

    private final RequestContextAccessor requestContextAccessor;

    public StatusController(RequestContextAccessor requestContextAccessor) {
        this.requestContextAccessor = requestContextAccessor;
    }

    @GetMapping("/healthz")
    public StatusResponse health() {
        return statusResponse();
    }

    @GetMapping("/api/v1/status")
    public StatusResponse status() {
        return statusResponse();
    }

    private StatusResponse statusResponse() {
        return new StatusResponse(
                ContractVersions.V1,
                "huaweidb-server",
                "ok",
                "0.1.0",
                requestContextAccessor.requireCurrent().requestId());
    }
}
