package com.elsaidi.TalebSaidi.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Resolves or generates a unique correlation ID per HTTP request (AUD-002, final.pdf pp. 67-68).
 * Propagates the ID to {@link CorrelationIdHolder}, SLF4J MDC, and the HTTP response header {@code X-Correlation-Id}.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String MDC_KEY = "correlationId";
    public static final String SHORT_MDC_KEY = "cid";
    public static final String HTTP_METHOD_MDC_KEY = "httpMethod";
    public static final String HTTP_PATH_MDC_KEY = "httpPath";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = resolveCorrelationId(request);
        CorrelationIdHolder.set(correlationId);
        MDC.put(MDC_KEY, correlationId);
        MDC.put(SHORT_MDC_KEY, correlationId);
        MDC.put(HTTP_METHOD_MDC_KEY, request.getMethod());
        MDC.put(HTTP_PATH_MDC_KEY, request.getRequestURI());
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(HTTP_PATH_MDC_KEY);
            MDC.remove(HTTP_METHOD_MDC_KEY);
            MDC.remove(SHORT_MDC_KEY);
            MDC.remove(MDC_KEY);
            CorrelationIdHolder.clear();
        }
    }

    private String resolveCorrelationId(HttpServletRequest request) {
        String header = request.getHeader(CORRELATION_ID_HEADER);
        if (header != null && !header.isBlank()) {
            return sanitize(header.trim());
        }
        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId != null && !requestId.isBlank()) {
            return sanitize(requestId.trim());
        }
        return UUID.randomUUID().toString();
    }

    private String sanitize(String input) {
        if (input.length() > 64) {
            return input.substring(0, 64);
        }
        return input;
    }
}
