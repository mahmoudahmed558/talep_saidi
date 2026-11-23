package com.elsaidi.TalebSaidi.common.security;

/**
 * Thread-local holder carrying the request or workflow correlation ID across layers
 * (e.g. into {@code AuditTrailPublisher} and logging MDC) (AUD-002, final.pdf pp. 67-68).
 */
public final class CorrelationIdHolder {

    private static final ThreadLocal<String> CORRELATION_ID = new ThreadLocal<>();

    private CorrelationIdHolder() {
    }

    public static void set(String correlationId) {
        CORRELATION_ID.set(correlationId);
    }

    public static String get() {
        return CORRELATION_ID.get();
    }

    public static void clear() {
        CORRELATION_ID.remove();
    }
}
