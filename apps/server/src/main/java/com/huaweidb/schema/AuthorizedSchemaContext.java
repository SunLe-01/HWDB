package com.huaweidb.schema;

import java.util.List;
import java.util.Objects;

public record AuthorizedSchemaContext(
        String semanticModelVersion,
        String semanticVersion,
        String policyVersion,
        String retrievalVersion,
        long maximumRows,
        List<DeniedAssetType> deniedAssetTypes,
        List<RetrievedSchemaChunk> chunks) {

    public AuthorizedSchemaContext {
        Objects.requireNonNull(semanticModelVersion, "semanticModelVersion");
        Objects.requireNonNull(semanticVersion, "semanticVersion");
        Objects.requireNonNull(policyVersion, "policyVersion");
        Objects.requireNonNull(retrievalVersion, "retrievalVersion");
        if (maximumRows < 1) {
            throw new IllegalArgumentException("maximumRows must be positive");
        }
        deniedAssetTypes =
                List.copyOf(
                        Objects.requireNonNull(deniedAssetTypes, "deniedAssetTypes").stream()
                                .distinct()
                                .sorted()
                                .toList());
        chunks = List.copyOf(Objects.requireNonNull(chunks, "chunks"));
    }

    public enum DeniedAssetType {
        METRIC,
        DIMENSION
    }
}
