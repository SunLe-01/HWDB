package com.huaweidb.model;

import com.huaweidb.schema.AuthorizedSchemaContext;
import java.util.Objects;

public record ModelGatewayRequest(
        String queryId,
        String question,
        String semanticModelVersion,
        String locale,
        AuthorizedSchemaContext authorizedSchema) {

    public ModelGatewayRequest {
        Objects.requireNonNull(queryId, "queryId");
        Objects.requireNonNull(question, "question");
        Objects.requireNonNull(semanticModelVersion, "semanticModelVersion");
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(authorizedSchema, "authorizedSchema");
    }
}
