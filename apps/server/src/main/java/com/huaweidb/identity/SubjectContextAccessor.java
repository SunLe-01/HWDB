package com.huaweidb.identity;

import com.huaweidb.contracts.v1.SubjectContext;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SubjectContextAccessor {

    public Optional<SubjectContext> current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof SubjectContext subjectContext) {
            return Optional.of(subjectContext);
        }
        return Optional.empty();
    }

    public SubjectContext requireCurrent() {
        return current().orElseThrow(AuthenticationRejectedException::new);
    }
}
