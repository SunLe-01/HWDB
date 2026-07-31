package com.huaweidb.queryproxy.api;

import com.huaweidb.contracts.v1.ErrorCode;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.SchemaInspectionRequest;
import com.huaweidb.queryproxy.schema.PhysicalSchemaInspector;
import com.huaweidb.queryproxy.security.ServiceRequestAuthenticator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.time.Instant;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/internal/v1/schema")
public class SchemaInspectionController {

    private static final int MAXIMUM_BODY_BYTES = 16 * 1024;

    private final ServiceRequestAuthenticator authenticator;
    private final PhysicalSchemaInspector inspector;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    SchemaInspectionController(
            ServiceRequestAuthenticator authenticator,
            PhysicalSchemaInspector inspector,
            ObjectMapper objectMapper,
            Validator validator) {
        this.authenticator = authenticator;
        this.inspector = inspector;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    @PostMapping(
            path = "/inspect",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PhysicalSchemaSnapshot> inspect(
            @RequestHeader(
                            value = ApprovedQueryController.SERVICE_IDENTITY_HEADER,
                            required = false)
                    String serviceIdentity,
            @RequestHeader(value = ApprovedQueryController.TIMESTAMP_HEADER, required = false)
                    String timestamp,
            @RequestHeader(value = ApprovedQueryController.SIGNATURE_HEADER, required = false)
                    String signature,
            @RequestBody byte[] body,
            HttpServletRequest servletRequest) {
        if (body.length == 0 || body.length > MAXIMUM_BODY_BYTES) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
        Instant authenticatedAt =
                authenticator.authenticate(serviceIdentity, timestamp, signature, body);
        SchemaInspectionRequest request = deserialize(body);
        servletRequest.setAttribute("huaweidb.request-id", request.requestId());
        if (!validator.validate(request).isEmpty()) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED);
        }
        authenticator.requireBoundLifetime(
                request.serviceIdentity(),
                request.issuedAt(),
                request.expiresAt(),
                authenticatedAt);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Request-ID", request.requestId())
                .header("X-Trace-ID", request.traceId())
                .body(inspector.inspect(request.dataSourceId()));
    }

    private SchemaInspectionRequest deserialize(byte[] body) {
        try {
            return objectMapper.readValue(body, SchemaInspectionRequest.class);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw new QueryProxyException(ErrorCode.REQUEST_VALIDATION_FAILED, exception);
        }
    }
}
