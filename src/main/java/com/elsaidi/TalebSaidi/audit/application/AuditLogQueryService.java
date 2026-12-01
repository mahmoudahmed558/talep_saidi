package com.elsaidi.TalebSaidi.audit.application;

import com.elsaidi.TalebSaidi.audit.api.AuditLogEntryView;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.CorrelationIdHolder;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Application service providing audited administrative inspection and PII-masked CSV export
 * of strictly append-only system activity (AUD-001, Wave 07 ISS-01).
 */
@Service
@RequiredArgsConstructor
public class AuditLogQueryService {

    public static final int MAX_EXPORT_ROWS = 5000;

    private static final Pattern EGYPTIAN_PHONE_PATTERN = Pattern.compile("\\b(?:\\+?20)?(01[0125]\\d{8})\\b");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("([a-zA-Z0-9._%+-])[a-zA-Z0-9._%+-]*(@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,})");
    private static final Set<String> REDACTED_META_KEYS = Set.of(
            "password", "passwordhash", "token", "accesstoken", "refreshtoken",
            "secret", "apikey", "rawcode", "codehash", "otp", "otpcode"
    );

    private final AuditLogQueryRepository auditLogQueryRepository;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional(readOnly = true)
    public Page<AuditLogEntryView> findAuditLogs(
            UUID actorId,
            String action,
            String entityType,
            String entityId,
            String correlationId,
            Instant from,
            Instant to,
            Pageable pageable
    ) {
        return auditLogQueryRepository.findAuditLogs(actorId, action, entityType, entityId, correlationId, from, to, pageable);
    }

    @Transactional(readOnly = true)
    public AuditLogEntryView getAuditLogById(Long id) {
        return auditLogQueryRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "Audit log record not found with id: " + id));
    }

    /**
     * Exports filtered audit entries as UTF-8 BOM CSV with strict PII/secret masking and CSV
     * formula-injection neutralization, while logging the export action itself to {@code audit_log}.
     */
    @Transactional
    public byte[] exportAuditLogsCsv(
            UUID actorId,
            String action,
            String entityType,
            String entityId,
            String correlationId,
            Instant from,
            Instant to,
            String reason,
            AuthenticatedUser actor
    ) {
        Page<AuditLogEntryView> page = auditLogQueryRepository.findAuditLogs(
                actorId, action, entityType, entityId, correlationId, from, to, PageRequest.of(0, MAX_EXPORT_ROWS));

        StringBuilder csv = new StringBuilder();
        csv.append('\uFEFF'); // UTF-8 BOM for Arabic Excel support
        csv.append("id,created_at,actor_id,actor_role,action,entity_type,entity_id,masked_ip,masked_meta\r\n");

        for (AuditLogEntryView row : page.getContent()) {
            csv.append(escapeCsv(String.valueOf(row.id()))).append(',');
            csv.append(escapeCsv(row.createdAt() != null ? row.createdAt().toString() : "")).append(',');
            csv.append(escapeCsv(row.actorId() != null ? row.actorId().toString() : "")).append(',');
            csv.append(escapeCsv(row.actorRole())).append(',');
            csv.append(escapeCsv(row.action())).append(',');
            csv.append(escapeCsv(row.entityType())).append(',');
            csv.append(escapeCsv(row.entityId())).append(',');
            csv.append(escapeCsv(maskIp(row.ip()))).append(',');
            csv.append(escapeCsv(serializeAndMaskMeta(row.meta()))).append("\r\n");
        }

        Map<String, Object> exportMeta = new LinkedHashMap<>();
        exportMeta.put("exportedRowCount", page.getNumberOfElements());
        exportMeta.put("totalMatchingRows", page.getTotalElements());
        if (action != null && !action.isBlank()) exportMeta.put("filterAction", action.trim());
        if (entityType != null && !entityType.isBlank()) exportMeta.put("filterEntityType", entityType.trim());
        if (correlationId != null && !correlationId.isBlank()) exportMeta.put("filterCorrelationId", correlationId.trim());
        exportMeta.put("reason", (reason != null && !reason.isBlank()) ? reason.trim() : "Super Admin masked CSV export");
        String cid = CorrelationIdHolder.get();
        if (cid != null && !cid.isBlank()) {
            exportMeta.put("correlationId", cid);
        }
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "AUDIT_LOG_EXPORTED",
                "AUDIT_LOG",
                "CSV_EXPORT",
                exportMeta
        );

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String serializeAndMaskMeta(Map<String, Object> meta) {
        if (meta == null || meta.isEmpty()) {
            return "{}";
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (var entry : meta.entrySet()) {
            String key = entry.getKey();
            String keyLower = key != null ? key.toLowerCase(Locale.ROOT) : "";
            if (REDACTED_META_KEYS.contains(keyLower) || keyLower.contains("secret") || keyLower.contains("password")) {
                sanitized.put(key, "[REDACTED]");
            } else if (entry.getValue() instanceof String strVal) {
                sanitized.put(key, maskPiiText(strVal));
            } else {
                sanitized.put(key, entry.getValue());
            }
        }
        try {
            return maskPiiText(objectMapper.writeValueAsString(sanitized));
        } catch (Exception ex) {
            return "{}";
        }
    }

    static String maskPiiText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        Matcher phoneMatcher = EGYPTIAN_PHONE_PATTERN.matcher(raw);
        StringBuffer phoneSb = new StringBuffer();
        while (phoneMatcher.find()) {
            String p = phoneMatcher.group(1);
            String masked = p.substring(0, 3) + "****" + p.substring(p.length() - 3);
            phoneMatcher.appendReplacement(phoneSb, Matcher.quoteReplacement(masked));
        }
        phoneMatcher.appendTail(phoneSb);

        Matcher emailMatcher = EMAIL_PATTERN.matcher(phoneSb.toString());
        return emailMatcher.replaceAll("$1***$2");
    }

    static String maskIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return "";
        }
        String trimmed = ip.trim();
        int lastDot = trimmed.lastIndexOf('.');
        if (lastDot > 0) {
            return trimmed.substring(0, lastDot + 1) + "***";
        }
        int lastColon = trimmed.lastIndexOf(':');
        if (lastColon > 0) {
            return trimmed.substring(0, lastColon + 1) + "****";
        }
        return "***";
    }

    static String escapeCsv(String value) {
        if (value == null) {
            return "\"\"";
        }
        String clean = value;
        if (!clean.isEmpty()) {
            char first = clean.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                clean = "'" + clean;
            }
        }
        return "\"" + clean.replace("\"", "\"\"") + "\"";
    }
}
