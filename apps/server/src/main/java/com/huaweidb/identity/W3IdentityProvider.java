package com.huaweidb.identity;

import java.util.Objects;

public final class W3IdentityProvider implements IdentityProvider {

    private final W3IdentityGateway gateway;

    public W3IdentityProvider(W3IdentityGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
    }

    @Override
    public AuthenticatedIdentity authenticate(AuthenticationCredential credential) {
        if (!(credential instanceof FederatedCredential federatedCredential)) {
            throw new AuthenticationRejectedException();
        }
        return gateway.authenticateAssertion(federatedCredential.assertion());
    }

    @Override
    public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
        return gateway.resolveActiveIdentity(subjectId);
    }
}
