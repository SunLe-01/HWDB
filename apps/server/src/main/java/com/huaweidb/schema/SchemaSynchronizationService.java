package com.huaweidb.schema;

import com.huaweidb.contracts.v1.RequestContext;
import com.huaweidb.contracts.v1.SubjectContext;

public interface SchemaSynchronizationService {

    SchemaSynchronizationResult synchronize(
            String semanticModelVersion, SubjectContext subject, RequestContext requestContext);
}
