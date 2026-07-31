package com.huaweidb.identity;

public final class AuthenticationRejectedException extends RuntimeException {

    public AuthenticationRejectedException() {
        super("Authentication was rejected");
    }

    public AuthenticationRejectedException(Throwable cause) {
        super("Authentication was rejected", cause);
    }
}
