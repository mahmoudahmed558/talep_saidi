package com.elsaidi.TalebSaidi.audit.api;

import com.elsaidi.TalebSaidi.audit.application.AuditLogQueryService;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Super Admin controller for immutable, append-only system audit log queries (AUD-001).
 * Strictly restricted to SUPER_ADMIN to protect sensitive organizational activity trails.
 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Audit Logs", description = "Query immutable append-only audit trail records with filters and pagination")
public class AdminAuditLogController {

    private final AuditLogQueryService auditLogQueryService;

    @GetMapping
    @Operation(summary = "Search and list audit logs with multi-attribute filtering and pagination")
    public ResponseEntity<ApiResponse<PageResponse<AuditLogEntryView>>> getAuditLogs(
            @RequestParam(name = "actorId", required = false) UUID actorId,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "entityType", required = false) String entityType,
            @RequestParam(name = "entityId", required = false) String entityId,
            @RequestParam(name = "correlationId", required = false) String correlationId,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        var page = auditLogQueryService.findAuditLogs(actorId, action, entityType, entityId, correlationId, from, to, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Audit logs retrieved successfully",
                PageResponse.of(page)
        ));
    }

    @GetMapping("/export")
    @Operation(summary = "Export filtered append-only audit logs as PII-masked CSV (records AUDIT_LOG_EXPORTED)")
    public ResponseEntity<byte[]> exportAuditLogsCsv(
            @RequestParam(name = "actorId", required = false) UUID actorId,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "entityType", required = false) String entityType,
            @RequestParam(name = "entityId", required = false) String entityId,
            @RequestParam(name = "correlationId", required = false) String correlationId,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(name = "reason", required = false) String reason,
            @AuthenticationPrincipal AuthenticatedUser actor
    ) {
        byte[] csvBytes = auditLogQueryService.exportAuditLogsCsv(
                actorId, action, entityType, entityId, correlationId, from, to, reason, actor);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment().filename("audit-logs-masked.csv").build());
        return ResponseEntity.ok().headers(headers).body(csvBytes);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a single audit log entry by its primary key ID")
    public ResponseEntity<ApiResponse<AuditLogEntryView>> getAuditLogById(
            @PathVariable("id") Long id
    ) {
        var entry = auditLogQueryService.getAuditLogById(id);
        return ResponseEntity.ok(ApiResponse.success(
                "Audit log entry retrieved successfully",
                entry
        ));
    }
}
