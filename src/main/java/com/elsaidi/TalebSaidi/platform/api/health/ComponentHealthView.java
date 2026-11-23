package com.elsaidi.TalebSaidi.platform.api.health;

import java.util.Map;

public record ComponentHealthView(
        String name,
        ComponentHealthStatus status,
        Long responseTimeMs,
        String summary,
        Map<String, Object> details
) {
    public static ComponentHealthView up(String name, Long responseTimeMs, String summary, Map<String, Object> details) {
        return new ComponentHealthView(name, ComponentHealthStatus.UP, responseTimeMs, summary, details != null ? details : Map.of());
    }

    public static ComponentHealthView degraded(String name, Long responseTimeMs, String summary, Map<String, Object> details) {
        return new ComponentHealthView(name, ComponentHealthStatus.DEGRADED, responseTimeMs, summary, details != null ? details : Map.of());
    }

    public static ComponentHealthView down(String name, Long responseTimeMs, String summary, Map<String, Object> details) {
        return new ComponentHealthView(name, ComponentHealthStatus.DOWN, responseTimeMs, summary, details != null ? details : Map.of());
    }
}
