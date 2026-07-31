package com.huaweidb.queryproxy.verification;

import com.huaweidb.contracts.v1.ExecuteApprovedQuery;
import java.util.List;
import java.util.Objects;

public record VerifiedQuery(
        ExecuteApprovedQuery request, String canonicalSql, String queryFingerprint) {

    public VerifiedQuery {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(canonicalSql, "canonicalSql");
        Objects.requireNonNull(queryFingerprint, "queryFingerprint");
    }

    public List<ExecuteApprovedQuery.QueryParameter> parameters() {
        return request.parameters();
    }
}
