-- ==============================================================================
-- Taleb Saidi LMS — PostgreSQL 18 Least-Privilege Role Separation (OPS-009, OPS-014)
-- Reference: final.pdf p. 48 & p. 93
--   1) lms_owner: owns schema & runs Flyway migrations ONLY during deployment
--   2) lms_app: runtime Spring Boot user — DML ONLY (no DDL), and INSERT/SELECT
--      ONLY on append-only audit_log (zero UPDATE/DELETE privilege!)
-- ==============================================================================

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'lms_app') THEN
        CREATE ROLE lms_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD 'REPLACE_AT_PROVISIONING_TIME';
    END IF;
END
$$;

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM lms_app;
GRANT USAGE ON SCHEMA public TO lms_app;

-- Grant standard DML on current and future business tables (never TRUNCATE, never DDL/owner)
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO lms_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO lms_app;

ALTER DEFAULT PRIVILEGES FOR ROLE lms_owner IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO lms_app;
ALTER DEFAULT PRIVILEGES FOR ROLE lms_owner IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO lms_app;

-- Enforce strict Append-Only privilege on audit_log & read-only validate privilege on flyway_schema_history
DO $$
BEGIN
    IF to_regclass('public.audit_log') IS NOT NULL THEN
        EXECUTE 'REVOKE UPDATE, DELETE, TRUNCATE ON TABLE public.audit_log FROM lms_app';
    END IF;
    IF to_regclass('public.flyway_schema_history') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT ON TABLE public.flyway_schema_history TO lms_app';
        EXECUTE 'REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE public.flyway_schema_history FROM lms_app';
    END IF;
END
$$;

-- Protect runtime connections from runaway queries & idle transactions (final.pdf p. 48)
ALTER ROLE lms_app SET statement_timeout = '15s';
ALTER ROLE lms_app SET idle_in_transaction_session_timeout = '30s';
