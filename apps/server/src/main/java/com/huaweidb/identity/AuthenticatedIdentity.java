package com.huaweidb.identity;

import com.huaweidb.contracts.v1.SubjectContext;
import java.util.Objects;

public record AuthenticatedIdentity(SubjectContext subjectContext, long tokenVersion) {

    public AuthenticatedIdentity {
        Objects.requireNonNull(subjectContext, "subjectContext");
        if (tokenVersion < 1) {
            throw new IllegalArgumentException("tokenVersion must be positive");
        }
    }
}
