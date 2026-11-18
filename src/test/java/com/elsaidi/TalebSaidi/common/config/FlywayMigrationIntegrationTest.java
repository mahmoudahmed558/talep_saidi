package com.elsaidi.TalebSaidi.common.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

class FlywayMigrationIntegrationTest {

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    @Test
    @EnabledIf("isDockerAvailable")
    @DisplayName("Flyway should execute migrate and validate cleanly on empty PostgreSQL 18 container")
    void flyway_shouldMigrateAndValidateOnCleanPostgres18() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18-alpine")
                .withDatabaseName("taleb_saidi_migration_test")
                .withUsername("postgres")
                .withPassword("postgres")) {
            postgres.start();

            Flyway flyway = Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .validateOnMigrate(true)
                    .cleanDisabled(true)
                    .load();

            MigrateResult result = flyway.migrate();
            assertThat(result.success).isTrue();

            flyway.validate();
        }
    }
}
