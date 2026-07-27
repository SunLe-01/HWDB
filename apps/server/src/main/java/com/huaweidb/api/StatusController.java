package com.huaweidb.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping
public class StatusController {

    private static final StatusResponse STATUS =
            new StatusResponse("huaweidb-server", "ok", "0.1.0");

    @GetMapping("/healthz")
    public StatusResponse health() {
        return STATUS;
    }

    @GetMapping("/api/v1/status")
    public StatusResponse status() {
        return STATUS;
    }

    public record StatusResponse(String service, String status, String version) {}
}
