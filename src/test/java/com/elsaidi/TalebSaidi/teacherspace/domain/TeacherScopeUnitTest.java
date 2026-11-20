package com.elsaidi.TalebSaidi.teacherspace.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TeacherScopeFilter;
import com.elsaidi.TalebSaidi.common.security.TeacherScopeResolver;
import com.elsaidi.TalebSaidi.common.security.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeacherScopeUnitTest {

    @AfterEach
    void cleanUpSecurityAndTenantContext() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    @DisplayName("TeacherScope enforces tenant match, anti-IDOR 404, request spoofing guard, and fail-closed keys")
    void teacherScope_guardsWorkCorrectly() {
        UUID teacherA = UUID.randomUUID();
        UUID teacherB = UUID.randomUUID();
        UUID moderatorA = UUID.randomUUID();

        TeacherScopeResolver stubResolver = new TeacherScopeResolver() {
            @Override
            public Optional<UUID> resolveActiveEffectiveTeacherId(AuthenticatedUser user) {
                return user.userId().equals(moderatorA) ? Optional.of(teacherA) : Optional.empty();
            }

            @Override
            public boolean canManage(AuthenticatedUser user, UUID teacherId, StaffPermission permission) {
                return user.userId().equals(moderatorA)
                        && teacherA.equals(teacherId)
                        && permission == StaffPermission.CONTENT_WRITE;
            }

            @Override
            public boolean canAccessSpace(AuthenticatedUser user, UUID teacherId) {
                return user.userId().equals(moderatorA) && teacherA.equals(teacherId);
            }

            @Override
            public Set<StaffPermission> resolveEffectivePermissions(AuthenticatedUser user) {
                return EnumSet.of(StaffPermission.CONTENT_WRITE);
            }
        };

        TeacherScope scope = new TeacherScope(stubResolver);
        setAuthenticatedPrincipal(new AuthenticatedUser(moderatorA, PlatformRoles.MODERATOR, UUID.randomUUID()));

        // Resolve via fallback to SecurityContextHolder
        assertThat(scope.requireEffectiveTeacherId()).isEqualTo(teacherA);
        assertThat(scope.canManage(teacherA, "CONTENT_WRITE")).isTrue();
        assertThat(scope.canManage(teacherA, "ESSAY_GRADE")).isFalse();
        assertThat(scope.canManage(teacherB, "CONTENT_WRITE")).isFalse();
        assertThat(scope.canManage(null, "CONTENT_WRITE")).isFalse();
        assertThat(scope.canAccessSpace(teacherA)).isTrue();
        assertThat(scope.canAccessSpace(teacherB)).isFalse();

        // Fail closed on typo / disallowed key
        assertThatThrownBy(() -> scope.canManage(teacherA, "PUBLISH"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PERMISSION_KEY);

        // Same-tenant vs cross-tenant assertions
        scope.assertSameTenant(teacherA);
        scope.assertOwnedOrNotFound(teacherA, "Course not found");
        scope.assertRequestTeacherIdMatches(teacherA);
        scope.assertRequestTeacherIdMatches(null);

        assertThatThrownBy(() -> scope.assertSameTenant(teacherB))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TENANT_ACCESS_DENIED);

        assertThatThrownBy(() -> scope.assertOwnedOrNotFound(teacherB, "Course not found"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        assertThatThrownBy(() -> scope.assertRequestTeacherIdMatches(teacherB))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TENANT_ACCESS_DENIED);

        // Programmatic permission enforcement
        assertThat(scope.requirePermission(StaffPermission.CONTENT_WRITE)).isEqualTo(teacherA);
        assertThatThrownBy(() -> scope.requirePermission(StaffPermission.REPORTS_VIEW))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.STAFF_PERMISSION_DENIED);
        assertThatThrownBy(() -> scope.requirePermission(teacherB, StaffPermission.CONTENT_WRITE))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TENANT_ACCESS_DENIED);
    }

    @Test
    @DisplayName("TeacherScopeFilter binds trusted effectiveTeacherId, ignores spoofed headers, and ALWAYS clears TenantContext")
    void teacherScopeFilter_ignoresHeadersAndAlwaysClearsContext() throws Exception {
        UUID realTeacherA = UUID.randomUUID();
        UUID spoofedTeacherB = UUID.randomUUID();
        UUID moderatorA = UUID.randomUUID();

        TeacherScopeResolver stubResolver = new TeacherScopeResolver() {
            @Override
            public Optional<UUID> resolveActiveEffectiveTeacherId(AuthenticatedUser user) {
                return Optional.of(realTeacherA);
            }

            @Override
            public boolean canManage(AuthenticatedUser user, UUID teacherId, StaffPermission permission) {
                return false;
            }

            @Override
            public boolean canAccessSpace(AuthenticatedUser user, UUID teacherId) {
                return false;
            }

            @Override
            public Set<StaffPermission> resolveEffectivePermissions(AuthenticatedUser user) {
                return Set.of();
            }
        };

        TeacherScopeFilter filter = new TeacherScopeFilter(stubResolver);
        setAuthenticatedPrincipal(new AuthenticatedUser(moderatorA, PlatformRoles.MODERATOR, UUID.randomUUID()));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/teacher/scope");
        request.addHeader("X-Teacher-Id", spoofedTeacherB.toString());
        request.setParameter("teacherId", spoofedTeacherB.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<UUID> observedInsideChain = new AtomicReference<>();
        FilterChain failingChain = (req, res) -> {
            observedInsideChain.set(TenantContext.getTenantId());
            throw new ServletException("Simulated downstream failure");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failingChain))
                .isInstanceOf(ServletException.class);

        // Inside request: bound strictly to realTeacherA, ignoring spoofed header/param
        assertThat(observedInsideChain.get()).isEqualTo(realTeacherA);
        // After request (even on exception): ThreadLocal strictly cleared!
        assertThat(TenantContext.getTenantId()).isNull();
    }

    private void setAuthenticatedPrincipal(AuthenticatedUser user) {
        var auth = new UsernamePasswordAuthenticationToken(
                user, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
