package com.huaweidb.schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

public record RetrievedSchemaChunk(
        String assetKey,
        String assetType,
        String domainId,
        String datasetId,
        String fieldId,
        String content,
        BigDecimal score,
        List<String> reasons) {

    public RetrievedSchemaChunk {
        Objects.requireNonNull(assetKey, "assetKey");
        Objects.requireNonNull(assetType, "assetType");
        Objects.requireNonNull(domainId, "domainId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(score, "score");
        reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
    }
}
