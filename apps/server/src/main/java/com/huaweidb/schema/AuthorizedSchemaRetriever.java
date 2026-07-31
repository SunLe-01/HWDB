package com.huaweidb.schema;

import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface AuthorizedSchemaRetriever {

    AuthorizedSchemaContext retrieve(
            String question,
            String semanticModelVersion,
            SubjectContext subject,
            RequestContext requestContext);
}
