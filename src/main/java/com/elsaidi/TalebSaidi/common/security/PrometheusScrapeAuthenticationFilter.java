package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.List;
import java.util.Objects;

/**
 * Dedicated least-privilege service-identity authenticator for Prometheus scraping of
 * {@code GET /actuator/prometheus} ONLY (PROD-CFG-09).
 *
 * <p>Security invariants:
 * <ul>
 *   <li>Strictly scoped to {@code GET /actuator/prometheus}; never authenticates any other endpoint.</li>
 *   <li>Grants strictly {@code ROLE_METRICS_SCRAPER} ({@link PlatformRoles#METRICS_SCRAPER}), never
 *       {@code SUPER_ADMIN} or any interactive user role.</li>
 *   <li>Supports read-only Docker Secret files ({@code app.observability.prometheus-scrape-token-file})
 *       with automatic reload on file modification time change for zero-downtime token rotation.</li>
 *   <li>Compares tokens in constant time ({@link MessageDigest#isEqual}) and never logs token values.</li>
 * </ul></p>
 */
@Slf4j
public class PrometheusScrapeAuthenticationFilter extends OncePerRequestFilter {

    public static final String PROMETHEUS_PATH = "/actuator/prometheus";
    public static final String SERVICE_PRINCIPAL = "svc:prometheus-scraper";
    private static final String BEARER_PREFIX = "Bearer ";

    private final AppProperties appProperties;
    private volatile FileTime cachedMtime;
    private volatile String cachedFilePath;
    private volatile byte[] cachedFileTokenBytes;

    public PrometheusScrapeAuthenticationFilter(AppProperties appProperties) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (!PROMETHEUS_PATH.equals(uri)) {
            return true;
        }
        String method = request.getMethod();
        return !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            String presented = header.substring(BEARER_PREFIX.length()).trim();
            byte[] expectedBytes = resolveExpectedTokenBytes();
            if (!presented.isEmpty() && expectedBytes != null && expectedBytes.length > 0) {
                byte[] presentedBytes = presented.getBytes(StandardCharsets.UTF_8);
                if (MessageDigest.isEqual(expectedBytes, presentedBytes)) {
                    var auth = new UsernamePasswordAuthenticationToken(
                            SERVICE_PRINCIPAL,
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + PlatformRoles.METRICS_SCRAPER)));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            }
        }
        chain.doFilter(request, response);
    }

    private byte[] resolveExpectedTokenBytes() {
        AppProperties.ObservabilityProperties obs = appProperties.getObservability();
        if (obs == null) {
            return null;
        }
        String filePath = obs.getPrometheusScrapeTokenFile();
        if (filePath != null && !filePath.isBlank()) {
            return readTokenFromFileWithRotationReload(filePath.trim());
        }
        String inline = obs.getPrometheusScrapeToken();
        if (inline != null && !inline.isBlank()) {
            return inline.trim().getBytes(StandardCharsets.UTF_8);
        }
        return null;
    }

    private byte[] readTokenFromFileWithRotationReload(String pathStr) {
        try {
            Path path = Path.of(pathStr);
            if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
                return null;
            }
            FileTime mtime = Files.getLastModifiedTime(path);
            if (pathStr.equals(cachedFilePath) && mtime.equals(cachedMtime) && cachedFileTokenBytes != null) {
                return cachedFileTokenBytes;
            }
            synchronized (this) {
                FileTime freshMtime = Files.getLastModifiedTime(path);
                if (pathStr.equals(cachedFilePath) && freshMtime.equals(cachedMtime) && cachedFileTokenBytes != null) {
                    return cachedFileTokenBytes;
                }
                String content = Files.readString(path, StandardCharsets.UTF_8).trim();
                byte[] bytes = content.isEmpty() ? null : content.getBytes(StandardCharsets.UTF_8);
                this.cachedFilePath = pathStr;
                this.cachedMtime = freshMtime;
                this.cachedFileTokenBytes = bytes;
                return bytes;
            }
        } catch (IOException ex) {
            log.warn("[METRICS_AUTH] Unable to read Prometheus scraper token file (path redacted from error detail)");
            return null;
        }
    }
}
