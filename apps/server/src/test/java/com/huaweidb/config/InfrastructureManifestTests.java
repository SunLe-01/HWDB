package com.huaweidb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

class InfrastructureManifestTests {

    private static final Path COMPOSE_FILE = Path.of("../../infra/compose/compose.yml").normalize();

    @Test
    void composeUsesLoopbackPortsNonRootUsersAndIsolatedNetworks() throws IOException {
        Map<?, ?> compose = loadCompose();
        Map<?, ?> services = map(compose.get("services"));

        assertThat(services.keySet().stream().map(Object::toString).toList())
                .containsExactlyInAnyOrder(
                        "postgres", "redis", "mysql", "model-stub", "query-proxy", "api", "web");
        for (Object serviceValue : services.values()) {
            Map<?, ?> service = map(serviceValue);
            assertThat(service.get("user").toString()).isNotEqualTo("root");
            for (Object port : list(service.get("ports"))) {
                assertThat(port.toString()).startsWith("127.0.0.1:");
            }
        }

        Map<?, ?> networks = map(compose.get("networks"));
        assertThat(map(networks.get("metadata")).get("internal")).isEqualTo(true);
        assertThat(map(networks.get("query-control")).get("internal")).isEqualTo(true);
        assertThat(map(networks.get("analytics")).get("internal")).isEqualTo(true);
        assertThat(map(networks.get("model")).get("internal")).isEqualTo(true);
        Map<?, ?> frontendNetwork = map(networks.get("frontend"));
        assertThat(frontendNetwork.get("driver")).isEqualTo("bridge");
        assertThat(frontendNetwork.containsKey("internal")).isFalse();
        Map<?, ?> loopbackNetwork = map(networks.get("loopback"));
        assertThat(loopbackNetwork.get("driver")).isEqualTo("bridge");
        assertThat(loopbackNetwork.containsKey("internal")).isFalse();
        Map<?, ?> loopbackOptions = map(loopbackNetwork.get("driver_opts"));
        assertThat(loopbackOptions.get("com.docker.network.bridge.host_binding_ipv4"))
                .isEqualTo("127.0.0.1");

        assertThat(networkNames(services.get("postgres")))
                .containsExactlyInAnyOrder("metadata", "loopback");
        assertThat(networkNames(services.get("redis")))
                .containsExactlyInAnyOrder("metadata", "loopback");
        assertThat(networkNames(services.get("mysql")))
                .containsExactlyInAnyOrder("analytics", "loopback");
        assertThat(networkNames(services.get("model-stub"))).containsExactly("model");
        assertThat(networkNames(services.get("query-proxy")))
                .containsExactlyInAnyOrder("query-control", "analytics");
        assertThat(networkNames(services.get("api")))
                .containsExactlyInAnyOrder("frontend", "metadata", "query-control", "model");
        assertThat(networkNames(services.get("web"))).containsExactly("frontend");
    }

    @Test
    void apiHasNoMysqlCredentialOrQueryDataNetwork() throws IOException {
        Map<?, ?> services = map(loadCompose().get("services"));
        Map<?, ?> api = map(services.get("api"));
        Map<?, ?> environment = map(api.get("environment"));

        assertThat(environment.keySet())
                .noneMatch(
                        name -> {
                            String key = name.toString();
                            return key.contains("QUERY_DATASOURCE")
                                    || key.contains("MYSQL")
                                    || key.contains("QUERY_DATASOURCE_PASSWORD");
                        });
        assertThat(list(api.get("networks")).stream().map(Object::toString).toList())
                .containsExactlyInAnyOrder("frontend", "metadata", "query-control", "model")
                .doesNotContain("analytics");
    }

    private static Map<?, ?> loadCompose() throws IOException {
        try (var reader = Files.newBufferedReader(COMPOSE_FILE)) {
            return map(new Yaml().load(reader));
        }
    }

    private static Map<?, ?> map(Object value) {
        if (value instanceof Map<?, ?> document) {
            return document;
        }
        throw new IllegalArgumentException("Expected a mapping in the Compose manifest");
    }

    private static List<?> list(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> values) {
            return values;
        }
        throw new IllegalArgumentException("Expected a list in the Compose manifest");
    }

    private static List<String> networkNames(Object serviceValue) {
        return list(map(serviceValue).get("networks")).stream().map(Object::toString).toList();
    }
}
