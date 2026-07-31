package com.huaweidb.api.security;

import com.huaweidb.contracts.v1.SubjectContext;
import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

final class SubjectAuthenticationToken extends AbstractAuthenticationToken {

    private final SubjectContext principal;

    SubjectAuthenticationToken(
            SubjectContext principal, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.principal = principal;
        super.setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public SubjectContext getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return principal.subjectId();
    }
}
