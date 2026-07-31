package com.huaweidb.schema;

public final class SchemaAuthorizationException extends RuntimeException {

    public SchemaAuthorizationException() {
        super("Schema synchronization requires data administration permission");
    }
}
