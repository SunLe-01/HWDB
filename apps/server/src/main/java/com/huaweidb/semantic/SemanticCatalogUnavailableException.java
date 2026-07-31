package com.huaweidb.semantic;

public final class SemanticCatalogUnavailableException extends RuntimeException {

    public SemanticCatalogUnavailableException() {
        super("Semantic catalog is unavailable");
    }
}
