package com.huaweidb.model;

public final class ModelGatewayException extends RuntimeException {

    public ModelGatewayException(Throwable cause) {
        super("Model gateway failed", cause);
    }
}
