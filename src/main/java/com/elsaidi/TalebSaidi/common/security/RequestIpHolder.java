package com.elsaidi.TalebSaidi.common.security;

/**
 * Thread-local holder carrying the resolved client IP address from the HTTP filter layer
 * down to application-layer abuse controls (e.g., {@code OtpAbuseGuard}) (ID-012).
 */
public final class RequestIpHolder {

    private static final ThreadLocal<String> CLIENT_IP = new ThreadLocal<>();

    private RequestIpHolder() {
    }

    public static void set(String clientIp) {
        CLIENT_IP.set(clientIp);
    }

    public static String get() {
        return CLIENT_IP.get();
    }

    public static void clear() {
        CLIENT_IP.remove();
    }
}
