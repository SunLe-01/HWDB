package com.huaweidb.schema;

public final class SchemaRetrievalException extends RuntimeException {

    public SchemaRetrievalException(Throwable cause) {
        super("Authorized schema retrieval failed", cause);
    }
}
