package com.huaweidb.identity;

public interface IdentityProvider {

    AuthenticatedIdentity authenticate(AuthenticationCredential credential);

    AuthenticatedIdentity resolveActiveIdentity(String subjectId);
}
