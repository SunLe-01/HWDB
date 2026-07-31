package com.huaweidb.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class ContainerRuntimeIT {

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(
                            DockerImageName.parse("pgvector/pgvector:0.8.1-pg17")
                                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("huaweidb_integration")
                    .withUsername("integration_user")
                    .withPassword("integration-only-postgres-password");

    @Container
    private static final MySQLContainer MYSQL =
            new MySQLContainer(DockerImageName.parse("mysql:8.4.6"))
                    .withDatabaseName("huaweidb_integration")
                    .withUsername("integration_user")
                    .withPassword("integration-only-mysql-password");

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.2.3-alpine"))
                    .withExposedPorts(6379);

    @Test
    void startsIsolatedPostgresMysqlAndRedisServices() throws Exception {
        try (var postgres =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                var statement = postgres.createStatement();
                var result = statement.executeQuery("SELECT current_database()")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).isEqualTo("huaweidb_integration");
        }
        try (var mysql =
                        DriverManager.getConnection(
                                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
                var statement = mysql.createStatement();
                var result = statement.executeQuery("SELECT DATABASE()")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).isEqualTo("huaweidb_integration");
        }
        try (Socket socket = new Socket(REDIS.getHost(), REDIS.getMappedPort(6379))) {
            OutputStream output = socket.getOutputStream();
            output.write("*1\r\n$4\r\nPING\r\n".getBytes(StandardCharsets.US_ASCII));
            output.flush();
            BufferedReader input =
                    new BufferedReader(
                            new InputStreamReader(
                                    socket.getInputStream(), StandardCharsets.US_ASCII));
            assertThat(input.readLine()).isEqualTo("+PONG");
        }
    }
}
