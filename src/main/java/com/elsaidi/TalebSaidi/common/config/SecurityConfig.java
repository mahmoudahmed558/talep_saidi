package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.security.AccessTokenAuthenticator;
import com.elsaidi.TalebSaidi.common.security.AuthRateLimitFilter;
import com.elsaidi.TalebSaidi.common.security.BearerTokenAuthenticationFilter;
import com.elsaidi.TalebSaidi.common.security.CaptchaVerifier;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdFilter;
import com.elsaidi.TalebSaidi.common.security.JsonSecurityErrorHandler;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.PrometheusScrapeAuthenticationFilter;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.TeacherScopeFilter;
import com.elsaidi.TalebSaidi.common.security.TeacherScopeResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder(AppProperties appProperties) {
        int strength = Math.max(12, appProperties.getSecurity().getPassword().getBcryptStrength());
        return new BCryptPasswordEncoder(strength);
    }

    /**
     * Disables Spring Boot's default {@code inMemoryUserDetailsManager} so no random development password
     * is ever generated or printed to startup logs (ID-014). All authentication flows through JWT / Auth API.
     */
    @Bean
    public UserDetailsService statelessUserDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Stateless JWT authentication only");
        };
    }

    @Configuration
    @EnableWebSecurity
    @ConditionalOnWebApplication
    static class WebSecurityFilterChainConfig {

        @Bean
        public SecurityFilterChain securityFilterChain(
                HttpSecurity http,
                AccessTokenAuthenticator accessTokenAuthenticator,
                TeacherScopeResolver teacherScopeResolver,
                RateLimitStore rateLimitStore,
                CaptchaVerifier captchaVerifier,
                AppProperties appProperties) throws Exception {
            JsonSecurityErrorHandler errorHandler = new JsonSecurityErrorHandler();
            // Filters are intentionally NOT Spring beans to avoid double registration as servlet filters.
            CorrelationIdFilter correlationIdFilter = new CorrelationIdFilter();
            AuthRateLimitFilter rateLimitFilter = new AuthRateLimitFilter(rateLimitStore, captchaVerifier, appProperties);
            PrometheusScrapeAuthenticationFilter prometheusScrapeFilter = new PrometheusScrapeAuthenticationFilter(appProperties);
            BearerTokenAuthenticationFilter bearerFilter = new BearerTokenAuthenticationFilter(accessTokenAuthenticator);
            TeacherScopeFilter teacherScopeFilter = new TeacherScopeFilter(teacherScopeResolver);
            return http
                    .cors(Customizer.withDefaults())
                    .csrf(AbstractHttpConfigurer::disable)
                    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .exceptionHandling(ex -> ex
                            .authenticationEntryPoint(errorHandler)
                            .accessDeniedHandler(errorHandler))
                    .addFilterBefore(bearerFilter, UsernamePasswordAuthenticationFilter.class)
                    .addFilterBefore(prometheusScrapeFilter, BearerTokenAuthenticationFilter.class)
                    .addFilterBefore(rateLimitFilter, PrometheusScrapeAuthenticationFilter.class)
                    .addFilterBefore(correlationIdFilter, AuthRateLimitFilter.class)
                    .addFilterAfter(teacherScopeFilter, BearerTokenAuthenticationFilter.class)
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers(
                                    "/api/v1/ping/**",
                                    "/api/v1/auth/register/**",
                                    "/api/v1/auth/login",
                                    "/api/v1/auth/refresh",
                                    "/api/v1/auth/logout",
                                    "/api/v1/auth/password/forgot",
                                    "/api/v1/auth/password/reset",
                                    "/api/v1/teachers/slug/**",
                                    "/api/v1/courses/**",
                                    "/api/v1/learning-paths/**",
                                    "/api/v1/public/**",
                                    "/api/v1/webhooks/**",
                                    "/actuator/health",
                                    "/actuator/health/**",
                                    "/swagger-ui/**",
                                    "/swagger-ui.html",
                                    "/v3/api-docs/**"
                            ).permitAll()
                            // Dedicated metrics-only service identity for Prometheus scraping (PROD-CFG-09)
                            .requestMatchers("/actuator/prometheus").hasRole(PlatformRoles.METRICS_SCRAPER)
                            // Restrict other non-health actuator endpoints (metrics/info) to SUPER_ADMIN (ID-014)
                            .requestMatchers("/actuator/**").hasRole(PlatformRoles.SUPER_ADMIN)
                            // Strict RBAC route namespaces (ID-011): SUPER_ADMIN separated from SUPPORT
                            .requestMatchers("/api/v1/admin/**").hasRole(PlatformRoles.SUPER_ADMIN)
                            .requestMatchers("/api/v1/support/**").hasAnyRole(PlatformRoles.SUPER_ADMIN, PlatformRoles.SUPPORT)
                            .requestMatchers("/api/v1/teacher/**").hasAnyRole(PlatformRoles.TEACHER, PlatformRoles.MODERATOR)
                            .requestMatchers("/api/v1/student/**").hasRole(PlatformRoles.STUDENT)
                            .anyRequest().authenticated()
                    )
                    .build();
        }
    }
}
