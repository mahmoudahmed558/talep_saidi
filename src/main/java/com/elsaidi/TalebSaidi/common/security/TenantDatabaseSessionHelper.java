package com.elsaidi.TalebSaidi.common.security;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * Transaction-local PostgreSQL session context helper for defense-in-depth multi-tenant auditing
 * and optional Row-Level Security policies (TEN-004, final.pdf §9.4 rule 5).
 *
 * <p>Sets {@code app.current_teacher_id} with {@code is_local = true}, so PostgreSQL automatically
 * clears the setting when the transaction commits or rolls back (safe for HikariCP connection pooling).</p>
 */
@Component
public class TenantDatabaseSessionHelper {

    private final JdbcClient jdbcClient;

    public TenantDatabaseSessionHelper(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    public void bindTransactionTenant(UUID teacherId) {
        Objects.requireNonNull(teacherId, "teacherId must not be null");
        jdbcClient.sql("SELECT set_config('app.current_teacher_id', :teacherId, true)")
                .param("teacherId", teacherId.toString())
                .query(String.class)
                .single();
    }

    public String currentTransactionTenant() {
        return jdbcClient.sql("SELECT current_setting('app.current_teacher_id', true)")
                .query(String.class)
                .optional()
                .orElse(null);
    }
}
