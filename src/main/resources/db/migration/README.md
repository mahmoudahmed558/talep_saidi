# Flyway Migrations Directory

All Flyway migration scripts reside in this folder (`classpath:db/migration`).

## Naming Standards:
- Versioned Migrations: `V<version>__<description>.sql` (e.g. `V001__identity.sql`)
- Repeatable Migrations (if applicable): `R__<description>.sql`

Refer to [FLYWAY_MIGRATION_POLICY.md](../../../../docs/FLYWAY_MIGRATION_POLICY.md) for full guidelines, zero-downtime rules, and PostgreSQL 18 standards.
