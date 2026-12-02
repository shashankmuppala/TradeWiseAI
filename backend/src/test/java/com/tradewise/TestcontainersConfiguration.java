package com.tradewise;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Same images as deploy/compose.yaml, so tests exercise the real TimescaleDB extension and Redis version. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    static final String TIMESCALE_IMAGE = "timescale/timescaledb:2.32.2-pg17";
    static final String REDIS_IMAGE = "redis:8.12.0";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(DockerImageName.parse(TIMESCALE_IMAGE).asCompatibleSubstituteFor("postgres"));
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>(DockerImageName.parse(REDIS_IMAGE)).withExposedPorts(6379);
    }
}
