# PRODUCTION_FLYWAY_PRIVILEGE_TEST_REPORT — Wave B (`PROD-CFG-05`)

- **Program:** Taleb Saidi LMS — Production Config Hardening (Wave B)
- **Finding ID:** `PROD-CFG-05` (`P0`, Least-Privilege DB Separation & Migration Safety)
- **Branch:** `release/rc-2026-12` (Wave B Commit: `20c872a06db0baa03b63d64683bf1f90dccec16d`, Parent Wave A: `e9f15fa2dee9765b6ee6c624e21b784fa77eb0bc`)
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — FIXED_VERIFIED`**

---

## 1. Root Cause & Architecture Fix

`ops/sql/init-least-privilege-roles.sql` correctly restricts the runtime role `lms_app` to DML-only privileges (no `CREATE` on `public`, no DDL, append-only `audit_log`, read-only `flyway_schema_history`). However, `application.yml` ran Flyway `migrate` at application boot using `DB_USER` (`lms_app`), and `deploy.sh` had no separate `lms_owner` migration step — causing production boot crashes or forcing operators to run the web app as `lms_owner`.

### Implemented Changes
1. **`FlywayExecutionModeConfig.java` (`common.config`):**
   - Registers a Spring Boot 4 `FlywayMigrationStrategy` controlled by `app.flyway.mode`:
     - `migrate` (default for local/test and `db-migrate` job): runs `flyway.migrate()`.
     - `validate-only` (active in `application-prod.yml` and `application-staging.yml`): runs strictly read-only inspection (`flyway.info()` + explicit check for `failedCount > 0`, `applied == 0`, `pending > 0` + `flyway.validate()`). Executes **zero DDL** and refuses application boot if the database is unmigrated, partially migrated, checksum-mismatched, or contains a failed (`success = false`) migration.
2. **`FlywayMigrateJobExitRunner.java` & `application-migrate.yml`:**
   - Dedicated `@Profile("migrate")` one-shot job configuration (`spring.main.web-application-type=none`, `spring.jpa.hibernate.ddl-auto=none`, `app.flyway.mode=migrate`, `app.flyway.exit-after-migrate=true`).
   - Connects exclusively via `DB_MIGRATOR_USER` / `DB_MIGRATOR_PASSWORD` (falling back to `POSTGRES_OWNER_USER` / `POSTGRES_PASSWORD`), runs Flyway `migrate` + `validate`, logs a non-secret summary, and closes the Spring context cleanly (`Exit 0`).
3. **`SecurityConfig.java` & `logback-spring.xml`:**
   - Scoped `WebSecurityFilterChainConfig` (`@EnableWebSecurity` + `SecurityFilterChain`) to `@ConditionalOnWebApplication` so non-web `db-migrate` executions do not instantiate HTTP filter chains while preserving 100% identical web security behavior.
   - Added `<springProfile name="migrate">` in `logback-spring.xml` outputting masked NDJSON (`MaskedJsonLogLayout`) strictly to stdout.
4. **`ops/docker-compose.prod.yml`, `ops/docker-compose.staging.yml` & `ops/scripts/deploy.sh`:**
   - Added one-shot `db-migrate` service (`profiles: ["migrate"]`, `restart: "no"`, `internal_net` only) reusing the immutable release backend image.
   - Explicitly scrubbed `POSTGRES_OWNER_USER: ""`, `POSTGRES_PASSWORD: ""`, `DB_MIGRATOR_USER: ""`, and `DB_MIGRATOR_PASSWORD: ""` from runtime `app-1` and `app-2` containers so owner credentials never exist in runtime app environments.
   - Updated `ops/scripts/deploy.sh` Step 3 to run `docker compose ... --profile migrate run --rm db-migrate` **before** rolling `app-1` and `app-2`; any migration failure aborts deployment immediately before touching running replicas.
5. **`ops/sql/init-least-privilege-roles.sql`:**
   - Made role creation (`NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT`) and `audit_log` / `flyway_schema_history` privilege tightening idempotent (safe both before and after initial migration) and explicitly granted `SELECT` on `flyway_schema_history` to `lms_app` while revoking `INSERT, UPDATE, DELETE, TRUNCATE`.

---

## 2. Verification Matrix (PostgreSQL 18 Integration + Live Docker Compose)

### A. Real PostgreSQL 18.6 Integration Test (`FlywayPrivilegeSeparationIntegrationTest`)

| # | Test Assertion | Result |
|---|---|---|
| 1 | `init-least-privilege-roles.sql` executes cleanly before first migration (idempotent) | **PASS** |
| 2 | `lms_app` in `validate-only` mode on empty DB throws `IllegalStateException` (`zero applied Flyway migrations`) without attempting DDL | **PASS** |
| 3 | `lms_owner` executes all 21 migrations cleanly on empty PostgreSQL 18.6 database | **PASS** |
| 4 | Re-applying `init-least-privilege-roles.sql` post-migration locks `audit_log` & `flyway_schema_history` | **PASS** |
| 5 | `lms_owner` re-run on already-migrated DB is idempotent (`0` new migrations) | **PASS** |
| 6 | `lms_app` passes `validate-only` cleanly (`SELECT` only, zero DDL) | **PASS** |
| 7 | `lms_app` owns `0` tables in `public` (`pg_tables WHERE tableowner='lms_app'` = `0`) | **PASS** |
| 8 | PostgreSQL 18 denies `CREATE TABLE`, `ALTER TABLE`, `DROP TABLE`, and `TRUNCATE TABLE` for `lms_app` | **PASS** |
| 9 | `lms_app` can `SELECT` `flyway_schema_history`, while `DELETE`/`UPDATE` are denied | **PASS** |
| 10 | `lms_app` `UPDATE`/`DELETE` on `audit_log` are denied (append-only enforced) | **PASS** |
| 11 | Pending migration (`V999__unapplied_test_gate.sql`) blocks `lms_app` startup (`pending Flyway migration`) | **PASS** |
| 12 | Failed migration record (`success = false` in `flyway_schema_history`) blocks `lms_app` startup (`failed Flyway migration`) | **PASS** |

> **Audit Discovery Caught & Fixed During Verification:** In Flyway 11, calling `flyway.validate()` alone did not reject a manually simulated failed migration row (`success = false`). We added an explicit `info.all()` scan checking `m.getState().isFailed()` inside `FlywayExecutionModeConfig`, closing that gap deterministically.

### B. Live Docker Compose Container Proof (`taleb-saidi-backend:wave-b-test`)

| # | Live Container Check | Observed Output | Verdict |
|---|---|---|---|
| 1 | `app-1` (`lms_app`) started BEFORE `db-migrate` | `Exit 1`, log contains `"zero applied Flyway migrations"`, `flyway_schema_history` remained absent (`to_regclass(...) IS NULL = t`) | **PASS** |
| 2 | `docker compose --profile migrate run --rm db-migrate` (empty PG18) | `Exit 0`, `Schema migration and validation PASSED`, `21` migrations applied, `OWNER_PASS_LEAKED=False` | **PASS** |
| 3 | `docker compose --profile migrate run --rm db-migrate` (already migrated DB) | `Exit 0`, `migrationsExecuted=0`, `OWNER_PASS_LEAKED=False` | **PASS** |
| 4 | `app-1` & `app-2` boot as `lms_app` after `db-migrate` | Both reached `/actuator/health/readiness` = `UP` and performed live DML (`INSERT` + `UPDATE` avatar) | **PASS** |
| 5 | Owner credentials absent from runtime containers & Docker image | `docker exec app-1/app-2`: `DB_USER=lms_app`, `PG_PW_LEN=0`, `MIG_PW_LEN=0`; `docker image inspect` ENV contains zero DB credentials | **PASS** |
| 6 | `deploy.sh` syntax & fail-fast migration gate | `bash -n ops/scripts/deploy.sh` Exit `0`; Step 3 aborts rollout on non-zero `db-migrate` exit before touching `app-1`/`app-2` | **PASS** |
