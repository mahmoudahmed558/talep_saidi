package com.elsaidi.TalebSaidi.common.audit;

import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.RequestIpHolder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Lightweight event publisher in {@code common.audit} allowing any business module to emit audit trails
 * without importing {@code audit} repositories or JPA entities directly (Modular Monolith boundary).
 */
@Component
public class AuditTrailPublisher {

    private final ApplicationEventPublisher eventPublisher;

    public AuditTrailPublisher(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    }

    public void publish(String action, String entityType, String entityId, Map<String, Object> metadata) {
        UUID actorId = null;
        String actorRole = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthenticatedUser user) {
            actorId = user.userId();
            actorRole = user.role();
        }
        publishAs(actorId, actorRole, action, entityType, entityId, metadata);
    }

    public void publishAs(
            UUID actorId,
            String actorRole,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> metadata) {
        String safeAction = Objects.requireNonNull(action, "action must not be null");
        Map<String, Object> safeMeta = new LinkedHashMap<>();
        if (metadata != null) {
            safeMeta.putAll(metadata);
        }
        String correlationId = CorrelationIdHolder.get();
        if (correlationId != null && !correlationId.isBlank() && !safeMeta.containsKey("correlationId")) {
            safeMeta.put("correlationId", correlationId);
        }
        eventPublisher.publishEvent(new AuditRecordEvent(
                actorId,
                actorRole,
                safeAction,
                entityType,
                entityId,
                RequestIpHolder.get(),
                Collections.unmodifiableMap(safeMeta),
                Instant.now()
        ));
    }
}
