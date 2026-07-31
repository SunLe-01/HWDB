package com.huaweidb.schema.internal;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SchemaInspectionRequest;
import com.huaweidb.contracts.v1.ServiceRequestSignature;
import com.huaweidb.schema.SchemaRetrievalException;
import com.huaweidb.schema.SchemaSnapshotGateway;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
class HttpSchemaSnapshotGateway implements SchemaSnapshotGateway {

    private static final String SERVICE_IDENTITY_HEADER = "X-HuaweiDB-Service-Identity";
    private static final String TIMESTAMP_HEADER = "X-HuaweiDB-Timestamp";
    private static final String SIGNATURE_HEADER = "X-HuaweiDB-Signature";

    private final HuaweiDbProperties properties;
    private final com.huaweidb.config.SchemaRetrievalProperties schemaProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final Clock clock;

    @Autowired
    HttpSchemaSnapshotGateway(
            HuaweiDbProperties properties,
            com.huaweidb.config.SchemaRetrievalProperties schemaProperties,
            ObjectMapper objectMapper) {
        this(
                properties,
                schemaProperties,
                objectMapper,
                createClient(properties),
                Clock.systemUTC());
    }

    HttpSchemaSnapshotGateway(
            HuaweiDbProperties properties,
            com.huaweidb.config.SchemaRetrievalProperties schemaProperties,
            ObjectMapper objectMapper,
            RestClient restClient,
            Clock clock) {
        this.properties = properties;
        this.schemaProperties = schemaProperties;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
        this.clock = clock;
    }

    @Override
    public PhysicalSchemaSnapshot inspect(RequestContext requestContext) {
        Instant issuedAt = Instant.now(clock);
        SchemaInspectionRequest request =
                new SchemaInspectionRequest(
                        ContractVersions.V1,
                        requestContext.requestId(),
                        requestContext.traceId(),
                        properties.queryProxy().serviceIdentity(),
                        schemaProperties.dataSourceId(),
                        issuedAt,
                        issuedAt.plus(properties.queryProxy().requestTtl()));
        try {
            byte[] body = objectMapper.writeValueAsBytes(request);
            String signature =
                    ServiceRequestSignature.sign(
                            properties
                                    .security()
                                    .serviceSigningKey()
                                    .reveal()
                                    .getBytes(StandardCharsets.UTF_8),
                            request.serviceIdentity(),
                            issuedAt,
                            body);
            PhysicalSchemaSnapshot snapshot =
                    restClient
                            .post()
                            .uri("/internal/v1/schema/inspect")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header(SERVICE_IDENTITY_HEADER, request.serviceIdentity())
                            .header(TIMESTAMP_HEADER, issuedAt.toString())
                            .header(SIGNATURE_HEADER, signature)
                            .body(body)
                            .retrieve()
                            .body(PhysicalSchemaSnapshot.class);
            if (snapshot == null
                    || !schemaProperties.dataSourceId().equals(snapshot.dataSourceId())) {
                throw new SchemaRetrievalException(null);
            }
            return snapshot;
        } catch (JacksonException | RestClientException exception) {
            throw new SchemaRetrievalException(exception);
        }
    }

    private static RestClient createClient(HuaweiDbProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.queryProxy().connectTimeout());
        factory.setReadTimeout(properties.queryProxy().readTimeout());
        return RestClient.builder()
                .baseUrl(properties.queryProxy().endpoint())
                .requestFactory(factory)
                .build();
    }
}
