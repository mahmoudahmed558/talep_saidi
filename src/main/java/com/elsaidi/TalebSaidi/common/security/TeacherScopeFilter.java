package com.elsaidi.TalebSaidi.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

/**
 * Servlet filter running immediately after {@link BearerTokenAuthenticationFilter} to resolve and bind
 * the server-trusted {@code effectiveTeacherId} into {@link TenantContext} for {@code TEACHER} and
 * {@code MODERATOR} principals (TEN-004).
 *
 * <p><strong>Security guarantees:</strong>
 * <ul>
 *   <li>NEVER reads {@code teacherId} from HTTP headers, query strings, cookies, or request bodies.</li>
 *   <li>ALWAYS clears {@link TenantContext} in a {@code finally} block to prevent thread-pool leakage.</li>
 * </ul></p>
 */
public class TeacherScopeFilter extends OncePerRequestFilter {

    private final TeacherScopeResolver scopeResolver;

    public TeacherScopeFilter(TeacherScopeResolver scopeResolver) {
        this.scopeResolver = Objects.requireNonNull(scopeResolver, "scopeResolver must not be null");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            TenantContext.clear();
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthenticatedUser user) {
                if (PlatformRoles.TEACHER.equals(user.role()) || PlatformRoles.MODERATOR.equals(user.role())) {
                    scopeResolver.resolveActiveEffectiveTeacherId(user)
                            .ifPresent(TenantContext::setTenantId);
                }
            }
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
