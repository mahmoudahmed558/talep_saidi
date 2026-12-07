package com.elsaidi.TalebSaidi.common.config;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.Locale;

/**
 * Enforces Flyway privilege separation between the privileged {@code db-migrate} job
 * ({@code lms_owner}, mode {@code migrate}) and least-privilege runtime application replicas
 * ({@code lms_app}, mode {@code validate-only}) (PROD-CFG-05).
 *
 * <p>In {@code validate-only} mode, the runtime application performs strictly read-only inspection
 * ({@code SELECT} on {@code flyway_schema_history}) and refuses to start if migrations have not
 * been applied, if pending migrations remain, or if any migration checksum/state is invalid.</p>
 */
@Slf4j
@Configuration
public class FlywayExecutionModeConfig {

    public static final String MODE_MIGRATE = "migrate";
    public static final String MODE_VALIDATE_ONLY = "validate-only";

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy(AppProperties appProperties) {
        return flyway -> executeStrategy(flyway, appProperties.getFlyway().getMode());
    }

    static void executeStrategy(Flyway flyway, String configuredMode) {
        String mode = configuredMode == null ? MODE_MIGRATE : configuredMode.trim().toLowerCase(Locale.ROOT);
        if (MODE_VALIDATE_ONLY.equals(mode)) {
            validateSchemaReadOnly(flyway);
            return;
        }
        if (MODE_MIGRATE.equals(mode)) {
            log.info("[FLYWAY] Execution mode=MIGRATE");
            MigrateResult result = flyway.migrate();
            log.info("[FLYWAY] Migration completed (migrationsExecuted={}, targetSchemaVersion={})",
                    result.migrationsExecuted, result.targetSchemaVersion);
            return;
        }
        throw new IllegalStateException(
                "Unsupported app.flyway.mode value: '" + configuredMode
                        + "'. Allowed values are 'migrate' and 'validate-only'.");
    }

    private static void validateSchemaReadOnly(Flyway flyway) {
        log.info("[FLYWAY] Execution mode=VALIDATE_ONLY (least-privilege runtime; zero DDL executed)");
        MigrationInfoService info;
        try {
            info = flyway.info();
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Flyway schema history could not be inspected in validate-only mode. "
                            + "Ensure the dedicated db-migrate job has run as lms_owner and lms_app holds SELECT on flyway_schema_history.",
                    ex);
        }

        MigrationInfo[] applied = info.applied();
        MigrationInfo[] pending = info.pending();
        long failedCount = Arrays.stream(info.all())
                .filter(m -> m.getState() != null && m.getState().isFailed())
                .count();
        if (failedCount > 0) {
            throw new IllegalStateException(
                    "Database contains " + failedCount + " failed Flyway migration(s). "
                            + "Repair and complete the dedicated db-migrate job as lms_owner before starting the application.");
        }
        if (applied.length == 0) {
            throw new IllegalStateException(
                    "Database has zero applied Flyway migrations (pending=" + pending.length
                            + "). Run the dedicated db-migrate job as lms_owner before starting the application.");
        }
        if (pending.length > 0) {
            throw new IllegalStateException(
                    "Database has " + pending.length + " pending Flyway migration(s). "
                            + "Run the dedicated db-migrate job as lms_owner before starting the application.");
        }

        // Validates checksums, failed migrations (success=false), missing/deleted migrations, and out-of-order rules
        flyway.validate();

        MigrationInfo current = info.current();
        String currentVersion = current != null && current.getVersion() != null
                ? current.getVersion().getVersion()
                : "unknown";
        log.info("[FLYWAY] Schema validation PASSED in VALIDATE_ONLY mode (currentVersion={}, applied={})",
                currentVersion, applied.length);
    }
}
