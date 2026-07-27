package com.huaweidb.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ContractSchemaTests {

    private static final Path CONTRACT_ROOT = Path.of("../../contracts/jsonschema").normalize();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesEveryJsonSchemaContract() throws IOException {
        List<Path> contracts;
        try (var paths = Files.list(CONTRACT_ROOT)) {
            contracts = paths.filter(path -> path.toString().endsWith(".json")).sorted().toList();
        }

        assertThat(contracts).isNotEmpty();
        for (Path contract : contracts) {
            JsonNode root = objectMapper.readTree(contract.toFile());
            assertThat(root.path("$schema").asText())
                    .isEqualTo("https://json-schema.org/draft/2020-12/schema");
            assertThat(root.path("$id").asText()).isNotBlank();
            assertThat(root.path("type").asText()).isEqualTo("object");
        }
    }
}
