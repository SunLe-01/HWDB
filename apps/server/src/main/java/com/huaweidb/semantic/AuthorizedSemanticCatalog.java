package com.huaweidb.semantic;

import com.huaweidb.contracts.v1.PolicyDecision;
import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.Objects;

public record AuthorizedSemanticCatalog(
        SemanticCatalog catalog,
        String policyVersion,
        PolicyDecision.DataConstraints dataConstraints) {

    public AuthorizedSemanticCatalog {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(policyVersion, "policyVersion");
        Objects.requireNonNull(dataConstraints, "dataConstraints");
    }
}
