package com.elsaidi.TalebSaidi.notification.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.notification.application.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API for user in-app notifications (REV-004, Specs pp. 20, 67-68, 105).
 * Enforces per-user scoped isolation and Anti-IDOR protections.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "User Notifications", description = "Query and acknowledge user in-app notifications")
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    @Operation(summary = "Get current authenticated user notifications with optional unread filter and pagination")
    public ResponseEntity<ApiResponse<PageResponse<NotificationItemView>>> getNotifications(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "unreadOnly", required = false) Boolean unreadOnly,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        var page = notificationService.findNotifications(user.userId(), unreadOnly, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Notifications retrieved successfully",
                PageResponse.of(page)
        ));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Get the total count of unread notifications for badge rendering")
    public ResponseEntity<ApiResponse<UnreadNotificationCountView>> getUnreadCount(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        var countView = notificationService.getUnreadCount(user.userId());
        return ResponseEntity.ok(ApiResponse.success(
                "Unread notification count retrieved successfully",
                countView
        ));
    }

    @PatchMapping("/{notificationId}/read")
    @Operation(summary = "Mark a single notification as read for the current user")
    public ResponseEntity<ApiResponse<NotificationItemView>> markAsRead(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable("notificationId") Long notificationId
    ) {
        var updated = notificationService.markNotificationAsRead(user.userId(), notificationId);
        return ResponseEntity.ok(ApiResponse.success(
                "Notification marked as read",
                updated
        ));
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark all unread notifications as read for the current user")
    public ResponseEntity<ApiResponse<MarkAllReadResponse>> markAllAsRead(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        var result = notificationService.markAllNotificationsAsRead(user.userId());
        return ResponseEntity.ok(ApiResponse.success(
                "All notifications marked as read",
                result
        ));
    }
}
