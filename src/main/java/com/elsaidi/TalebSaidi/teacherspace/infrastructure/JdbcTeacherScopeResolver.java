package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScopeResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Live PostgreSQL-backed implementation of {@link TeacherScopeResolver} (TEN-003, TEN-004, final.pdf §9.3–9.4).
 *
 * <p>Reads directly from indexed {@code teacher_profiles}, {@code teacher_staff}, and {@code staff_permissions}
 * tables on every check so permission revocations and staff/teacher suspensions take effect immediately
 * without waiting for JWT expiration.</p>
 */
@Component
public class JdbcTeacherScopeResolver implements TeacherScopeResolver {

    private final JdbcClient jdbcClient;

    public JdbcTeacherScopeResolver(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    @Override
    public Optional<UUID> resolveActiveEffectiveTeacherId(AuthenticatedUser user) {
        if (user == null || user.userId() == null || user.role() == null) {
            return Optional.empty();
        }
        if (PlatformRoles.TEACHER.equals(user.role())) {
            return jdbcClient.sql("""
                            SELECT user_id
                            FROM teacher_profiles
                            WHERE user_id = :userId
                              AND status = 'ACTIVE'
                            """)
                    .param("userId", user.userId())
                    .query(UUID.class)
                    .optional();
        }
        if (PlatformRoles.MODERATOR.equals(user.role())) {
            return jdbcClient.sql("""
                            SELECT s.teacher_id
                            FROM teacher_staff s
                            JOIN teacher_profiles t ON t.user_id = s.teacher_id
                            WHERE s.staff_user_id = :staffUserId
                              AND s.status = 'ACTIVE'
                              AND t.status = 'ACTIVE'
                            """)
                    .param("staffUserId", user.userId())
                    .query(UUID.class)
                    .optional();
        }
        return Optional.empty();
    }

    @Override
    public boolean canManage(AuthenticatedUser user, UUID teacherId, StaffPermission permission) {
        if (user == null || user.userId() == null || teacherId == null || permission == null) {
            return false;
        }
        if (PlatformRoles.TEACHER.equals(user.role())) {
            if (!user.userId().equals(teacherId)) {
                return false;
            }
            return Boolean.TRUE.equals(jdbcClient.sql("""
                            SELECT EXISTS (
                                SELECT 1
                                FROM teacher_profiles
                                WHERE user_id = :teacherId
                                  AND status = 'ACTIVE'
                            )
                            """)
                    .param("teacherId", teacherId)
                    .query(Boolean.class)
                    .single());
        }
        if (PlatformRoles.MODERATOR.equals(user.role())) {
            return Boolean.TRUE.equals(jdbcClient.sql("""
                            SELECT EXISTS (
                                SELECT 1
                                FROM teacher_staff s
                                JOIN teacher_profiles t ON t.user_id = s.teacher_id
                                JOIN staff_permissions sp ON sp.staff_id = s.id
                                WHERE s.staff_user_id = :staffUserId
                                  AND s.teacher_id = :teacherId
                                  AND s.status = 'ACTIVE'
                                  AND t.status = 'ACTIVE'
                                  AND sp.permission = :permission
                            )
                            """)
                    .param("staffUserId", user.userId())
                    .param("teacherId", teacherId)
                    .param("permission", permission.name())
                    .query(Boolean.class)
                    .single());
        }
        return false;
    }

    @Override
    public boolean canAccessSpace(AuthenticatedUser user, UUID teacherId) {
        if (user == null || user.userId() == null || teacherId == null) {
            return false;
        }
        if (PlatformRoles.TEACHER.equals(user.role())) {
            if (!user.userId().equals(teacherId)) {
                return false;
            }
            return Boolean.TRUE.equals(jdbcClient.sql("""
                            SELECT EXISTS (
                                SELECT 1
                                FROM teacher_profiles
                                WHERE user_id = :teacherId
                                  AND status = 'ACTIVE'
                            )
                            """)
                    .param("teacherId", teacherId)
                    .query(Boolean.class)
                    .single());
        }
        if (PlatformRoles.MODERATOR.equals(user.role())) {
            return Boolean.TRUE.equals(jdbcClient.sql("""
                            SELECT EXISTS (
                                SELECT 1
                                FROM teacher_staff s
                                JOIN teacher_profiles t ON t.user_id = s.teacher_id
                                WHERE s.staff_user_id = :staffUserId
                                  AND s.teacher_id = :teacherId
                                  AND s.status = 'ACTIVE'
                                  AND t.status = 'ACTIVE'
                            )
                            """)
                    .param("staffUserId", user.userId())
                    .param("teacherId", teacherId)
                    .query(Boolean.class)
                    .single());
        }
        return false;
    }

    @Override
    public Set<StaffPermission> resolveEffectivePermissions(AuthenticatedUser user) {
        if (user == null || user.userId() == null || user.role() == null) {
            return Collections.emptySet();
        }
        if (PlatformRoles.TEACHER.equals(user.role())) {
            boolean active = Boolean.TRUE.equals(jdbcClient.sql("""
                            SELECT EXISTS (
                                SELECT 1
                                FROM teacher_profiles
                                WHERE user_id = :userId
                                  AND status = 'ACTIVE'
                            )
                            """)
                    .param("userId", user.userId())
                    .query(Boolean.class)
                    .single());
            return active ? Collections.unmodifiableSet(EnumSet.allOf(StaffPermission.class)) : Collections.emptySet();
        }
        if (PlatformRoles.MODERATOR.equals(user.role())) {
            List<String> keys = jdbcClient.sql("""
                            SELECT sp.permission
                            FROM teacher_staff s
                            JOIN teacher_profiles t ON t.user_id = s.teacher_id
                            JOIN staff_permissions sp ON sp.staff_id = s.id
                            WHERE s.staff_user_id = :staffUserId
                              AND s.status = 'ACTIVE'
                              AND t.status = 'ACTIVE'
                            """)
                    .param("staffUserId", user.userId())
                    .query(String.class)
                    .list();
            if (keys.isEmpty()) {
                return Collections.emptySet();
            }
            EnumSet<StaffPermission> set = EnumSet.noneOf(StaffPermission.class);
            for (String key : keys) {
                try {
                    set.add(StaffPermission.valueOf(key));
                } catch (IllegalArgumentException ignored) {
                    // Fail-closed: ignore any unrecognized legacy key rather than failing reads
                }
            }
            return Collections.unmodifiableSet(set);
        }
        return Collections.emptySet();
    }
}
