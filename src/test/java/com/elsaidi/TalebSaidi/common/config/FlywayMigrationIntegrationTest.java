package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.assertj.core.api.Assertions.assertThat;

class FlywayMigrationIntegrationTest {

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @Test
    @EnabledIf("isPostgres18Available")
    @DisplayName("Flyway should execute migrate and validate cleanly on empty PostgreSQL 18 database")
    void flyway_shouldMigrateAndValidateOnCleanPostgres18() {
        try (Postgres18TestServer postgres = Postgres18TestServer.start()) {
            Flyway flyway = Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .validateOnMigrate(true)
                    .cleanDisabled(true)
                    .outOfOrder(false)
                    .load();

            MigrateResult result = flyway.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isGreaterThanOrEqualTo(1);

            flyway.validate();
        }
    }
}
