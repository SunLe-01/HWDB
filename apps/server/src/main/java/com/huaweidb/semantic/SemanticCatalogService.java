package com.huaweidb.semantic;

import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface SemanticCatalogService {

    AuthorizedSemanticCatalog loadAuthorizedCatalog(
            String semanticModelVersion, SubjectContext subject, RequestContext requestContext);
}
