package com.elsaidi.TalebSaidi.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Post-migration validation & clean exit runner active strictly under {@code @Profile("migrate")}
 * for the isolated one-shot {@code db-migrate} deployment job (PROD-CFG-05).
 */
@Slf4j
@Component
@Profile("migrate")
@RequiredArgsConstructor
public class FlywayMigrateJobExitRunner implements ApplicationRunner {

    private final Flyway flyway;
    private final AppProperties appProperties;
    private final ConfigurableApplicationContext applicationContext;

    @Override
    public void run(ApplicationArguments args) {
        flyway.validate();
        MigrationInfoService info = flyway.info();
        MigrationInfo current = info.current();
        String currentVersion = current != null && current.getVersion() != null
                ? current.getVersion().getVersion()
                : "none";
        log.info("[FLYWAY_MIGRATE_JOB] Schema migration and validation PASSED (currentVersion={}, applied={}, pending={})",
                currentVersion, info.applied().length, info.pending().length);
        if (appProperties.getFlyway().isExitAfterMigrate()) {
            log.info("[FLYWAY_MIGRATE_JOB] One-shot migration job completed; closing Spring context cleanly.");
            applicationContext.close();
        }
    }
}
