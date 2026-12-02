package com.tradewise;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class FlywayMigrationIT {

    @Autowired
    Flyway flyway;

    @Autowired
    JdbcClient jdbc;

    @Test
    void createsAllSchemas() {
        List<String> schemas = jdbc.sql("SELECT schema_name FROM information_schema.schemata")
                .query(String.class).list();

        assertThat(schemas).contains("ref", "md", "fa", "strat", "rec", "bt", "paper", "ops");
    }

    @Test
    void enablesTimescaleExtension() {
        String version = jdbc.sql("SELECT extversion FROM pg_extension WHERE extname = 'timescaledb'")
                .query(String.class).single();

        assertThat(version).startsWith("2.");
    }

    @Test
    void rerunningMigrationsIsANoOp() {
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(flyway.info().pending()).isEmpty();
    }
}
