package com.huaweidb.orchestration;

import java.util.Objects;

public record QueryExport(String fileName, String content) {

    public QueryExport {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(content, "content");
    }
}
