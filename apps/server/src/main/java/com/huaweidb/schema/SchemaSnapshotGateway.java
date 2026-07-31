package com.huaweidb.schema;

import com.huaweidb.contracts.v1.PhysicalSchemaSnapshot;
import com.huaweidb.contracts.v1.RequestContext;

public interface SchemaSnapshotGateway {

    PhysicalSchemaSnapshot inspect(RequestContext requestContext);
}
