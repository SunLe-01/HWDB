package com.huaweidb.semantic.internal;

import com.huaweidb.contracts.v1.SemanticCatalog;
import java.util.Optional;

interface SemanticCatalogRepository {

    Optional<SemanticCatalog> findPublished(String semanticModelVersion);
}
