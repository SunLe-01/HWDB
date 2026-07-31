package com.huaweidb.identity;

public interface W3IdentityGateway {

    AuthenticatedIdentity authenticateAssertion(String assertion);

    AuthenticatedIdentity resolveActiveIdentity(String subjectId);
}
