package com.huaweidb.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SubjectContext;
import java.util.List;
import org.junit.jupiter.api.Test;

class IdentityProviderContractTests {

    @Test
    void w3ProviderUsesTheSameCallerContractAsLocalProviders() {
        AuthenticatedIdentity expected = identity();
        IdentityProvider local = new FixedIdentityProvider(expected);
        IdentityProvider w3 =
                new W3IdentityProvider(
                        new W3IdentityGateway() {
                            @Override
                            public AuthenticatedIdentity authenticateAssertion(String assertion) {
                                return expected;
                            }

                            @Override
                            public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
                                return expected;
                            }
                        });

        assertThat(authenticateSubject(local, new LocalPasswordCredential("user", "secret")))
                .isEqualTo(expected.subjectContext());
        assertThat(authenticateSubject(w3, new FederatedCredential("signed-assertion")))
                .isEqualTo(expected.subjectContext());
        assertThatThrownBy(
                        () -> w3.authenticate(new LocalPasswordCredential("user", "not-federated")))
                .isInstanceOf(AuthenticationRejectedException.class);
    }

    @Test
    void sensitiveCredentialsNeverRenderTheirValues() {
        assertThat(new LocalPasswordCredential("user", "sensitive-password").toString())
                .doesNotContain("sensitive-password");
        assertThat(new FederatedCredential("sensitive-assertion").toString())
                .doesNotContain("sensitive-assertion");
    }

    private static SubjectContext authenticateSubject(
            IdentityProvider provider, AuthenticationCredential credential) {
        return provider.authenticate(credential).subjectContext();
    }

    private static AuthenticatedIdentity identity() {
        return new AuthenticatedIdentity(
                new SubjectContext(
                        ContractVersions.V1,
                        "subject-1",
                        SubjectContext.SubjectType.USER,
                        "org-1",
                        List.of("ANALYST"),
                        List.of(new SubjectContext.SubjectAttribute("region", "EAST")),
                        1L),
                1L);
    }

    private record FixedIdentityProvider(AuthenticatedIdentity identity)
            implements IdentityProvider {

        @Override
        public AuthenticatedIdentity authenticate(AuthenticationCredential credential) {
            return identity;
        }

        @Override
        public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
            return identity;
        }
    }
}
