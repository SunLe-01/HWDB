package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class MigrationResourceTests {

    @Test
    void providesSeparateMetadataAndAuditBaselines() throws IOException {
        String metadata = read("db/migration/metadata/V1__create_metadata_baseline.sql");
        String audit = read("db/migration/audit/V1__create_audit_baseline.sql");

        assertThat(metadata).contains("CREATE SCHEMA IF NOT EXISTS metadata");
        assertThat(audit).contains("CREATE SCHEMA IF NOT EXISTS audit");
        assertThat(metadata).doesNotContain("dbgpt_retail_analytics");
        assertThat(audit).doesNotContain("dbgpt_retail_analytics");
    }

    private static String read(String path) throws IOException {
        try (var input = new ClassPathResource(path).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
