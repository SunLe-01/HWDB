package com.huaweidb.identity;

import java.util.Objects;

public record FederatedCredential(String assertion) implements AuthenticationCredential {

    public FederatedCredential {
        Objects.requireNonNull(assertion, "assertion");
    }

    @Override
    public String toString() {
        return "FederatedCredential[assertion=[REDACTED]]";
    }
}
