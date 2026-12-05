package com.wheelshiftpro.controller.notifications;

import com.wheelshiftpro.dto.request.notifications.CreateNotificationEventRequest;
import com.wheelshiftpro.dto.request.notifications.CreateNotificationJobRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationEventResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationJobResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationStatsResponse;
import com.wheelshiftpro.dto.response.notifications.SseTicketResponse;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.notification.NotificationSseEmitterManager;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.service.notifications.NotificationService;
import com.wheelshiftpro.service.notifications.SseTicketService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Notification endpoints.
 *
 * <p>The {@code /me} endpoints derive the recipient from the authenticated employee and are what
 * the frontend should use. The {@code /recipient/{type}/{id}} endpoints are kept for admin
 * tooling: non-admins may only address themselves ({@code EMPLOYEE/<own id>}); anything else is 403.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notifications", description = "Notification management endpoints")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationSseEmitterManager sseEmitterManager;
    private final SseTicketService sseTicketService;

    // ── Admin: create ────────────────────────────────────────────────────────

    @PostMapping("/events")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATIONS_ADMIN + "')")
    @Operation(summary = "Create a notification event", description = "Creates a new notification event and generates jobs for recipients")
    public ResponseEntity<ApiResponse<NotificationEventResponse>> createEvent(
            @Valid @RequestBody CreateNotificationEventRequest request) {
        NotificationEventResponse response = notificationService.createNotificationEvent(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }

    @PostMapping("/jobs")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATIONS_ADMIN + "')")
    @Operation(summary = "Create a notification job", description = "Creates a specific notification job for a recipient")
    public ResponseEntity<ApiResponse<NotificationJobResponse>> createJob(
            @Valid @RequestBody CreateNotificationJobRequest request) {
        NotificationJobResponse response = notificationService.createNotificationJob(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }

    @GetMapping("/events")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATIONS_ADMIN + "')")
    @Operation(summary = "Get all notification events", description = "Retrieves all notification events")
    public ResponseEntity<ApiResponse<PageResponse<NotificationEventResponse>>> getAllEvents(
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationEventResponse> events = notificationService.getAllEvents(pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(events)));
    }

    // ── Current employee (/me) ───────────────────────────────────────────────

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get my notifications", description = "Notifications of the authenticated employee, newest first")
    public ResponseEntity<ApiResponse<PageResponse<NotificationJobResponse>>> getMyNotifications(
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationJobResponse> notifications = notificationService.getNotificationsForRecipient(
                RecipientType.EMPLOYEE, CurrentEmployee.requireId(), channel, pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(notifications)));
    }

    @GetMapping("/me/unread-count")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get my unread count", description = "Unread notification count of the authenticated employee")
    public ResponseEntity<ApiResponse<Long>> getMyUnreadCount(
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel) {
        Long count = notificationService.getUnreadCount(RecipientType.EMPLOYEE, CurrentEmployee.requireId(), channel);
        return ResponseEntity.ok(ApiResponse.success(count));
    }

    @GetMapping("/me/stats")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get my notification statistics", description = "Notification statistics of the authenticated employee")
    public ResponseEntity<ApiResponse<NotificationStatsResponse>> getMyStats() {
        NotificationStatsResponse stats = notificationService.getNotificationStats(
                RecipientType.EMPLOYEE, CurrentEmployee.requireId());
        return ResponseEntity.ok(ApiResponse.success(stats));
    }

    @PutMapping("/me/read-all")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark all my notifications as read")
    public ResponseEntity<ApiResponse<Void>> markAllMineAsRead(
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel) {
        notificationService.markAllNotificationsAsRead(RecipientType.EMPLOYEE, CurrentEmployee.requireId(), channel);
        return ResponseEntity.ok(ApiResponse.<Void>success("All notifications marked as read", null));
    }

    @PostMapping("/stream-ticket")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Issue an SSE ticket",
               description = "Returns a single-use ticket (valid ~60 s) for opening GET /notifications/stream/me?ticket=… "
                       + "with a native EventSource, which cannot send an Authorization header")
    public ResponseEntity<ApiResponse<SseTicketResponse>> issueStreamTicket() {
        SseTicketResponse ticket = sseTicketService.issueTicket(CurrentEmployee.requireId());
        return ResponseEntity.ok(ApiResponse.success(ticket));
    }

    /**
     * SSE stream of the authenticated employee's notifications.
     *
     * <p>Authenticate with {@code Authorization: Bearer <jwt>} (e.g. fetch-event-source) or with a
     * one-time {@code ?ticket=} from {@code POST /stream-ticket} (native EventSource).
     * Events: {@code connected} once on subscribe, {@code notification} per notification
     * (NotificationJobResponse JSON); a {@code :heartbeat} comment is sent every ~25 s.
     */
    @GetMapping(value = "/stream/me", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Subscribe to my real-time notifications",
               description = "SSE stream for the authenticated employee. Auth via Bearer header or ?ticket= from POST /stream-ticket")
    public SseEmitter streamMyNotifications() {
        return sseEmitterManager.addEmitter(RecipientType.EMPLOYEE, CurrentEmployee.requireId());
    }

    // ── By recipient (admin tooling; self only for non-admins) ───────────────

    @GetMapping("/recipient/{recipientType}/{recipientId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get notifications for recipient", description = "Non-admins may only read their own (EMPLOYEE/<own id>)")
    public ResponseEntity<ApiResponse<PageResponse<NotificationJobResponse>>> getNotificationsForRecipient(
            @PathVariable RecipientType recipientType,
            @PathVariable Long recipientId,
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        assertCanAccessRecipient(recipientType, recipientId);
        Page<NotificationJobResponse> notifications = notificationService.getNotificationsForRecipient(
                recipientType, recipientId, channel, pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(notifications)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get notification by ID", description = "Retrieves a specific notification by ID")
    public ResponseEntity<ApiResponse<NotificationJobResponse>> getNotificationById(@PathVariable Long id) {
        NotificationJobResponse notification = notificationService.getNotificationById(id);
        assertCanAccessRecipient(notification.getRecipientType(), notification.getRecipientId());
        return ResponseEntity.ok(ApiResponse.success(notification));
    }

    @PutMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark notification as read", description = "Marks a notification as read (recipient or admin only)")
    public ResponseEntity<ApiResponse<NotificationJobResponse>> markAsRead(@PathVariable Long id) {
        NotificationJobResponse notification = notificationService.markNotificationAsRead(id);
        return ResponseEntity.ok(ApiResponse.success(notification));
    }

    @PutMapping("/recipient/{recipientType}/{recipientId}/read-all")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark all notifications as read", description = "Non-admins may only address themselves")
    public ResponseEntity<ApiResponse<Void>> markAllAsRead(
            @PathVariable RecipientType recipientType,
            @PathVariable Long recipientId,
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel) {
        assertCanAccessRecipient(recipientType, recipientId);
        notificationService.markAllNotificationsAsRead(recipientType, recipientId, channel);
        return ResponseEntity.ok(ApiResponse.<Void>success("All notifications marked as read", null));
    }

    @GetMapping("/recipient/{recipientType}/{recipientId}/stats")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get notification statistics", description = "Non-admins may only address themselves")
    public ResponseEntity<ApiResponse<NotificationStatsResponse>> getStats(
            @PathVariable RecipientType recipientType,
            @PathVariable Long recipientId) {
        assertCanAccessRecipient(recipientType, recipientId);
        NotificationStatsResponse stats = notificationService.getNotificationStats(recipientType, recipientId);
        return ResponseEntity.ok(ApiResponse.success(stats));
    }

    @GetMapping("/recipient/{recipientType}/{recipientId}/unread-count")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get unread notification count", description = "Non-admins may only address themselves")
    public ResponseEntity<ApiResponse<Long>> getUnreadCount(
            @PathVariable RecipientType recipientType,
            @PathVariable Long recipientId,
            @RequestParam(defaultValue = "IN_APP") NotificationChannel channel) {
        assertCanAccessRecipient(recipientType, recipientId);
        Long count = notificationService.getUnreadCount(recipientType, recipientId, channel);
        return ResponseEntity.ok(ApiResponse.success(count));
    }

    /**
     * SSE stream for an arbitrary recipient. Kept for admin tooling; use {@code /stream/me}.
     */
    @GetMapping(value = "/stream/{recipientType}/{recipientId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Subscribe to a recipient's real-time notifications",
               description = "Non-admins may only subscribe to themselves; prefer /stream/me")
    public SseEmitter streamNotifications(
            @PathVariable RecipientType recipientType,
            @PathVariable Long recipientId) {
        assertCanAccessRecipient(recipientType, recipientId);
        return sseEmitterManager.addEmitter(recipientType, recipientId);
    }

    private void assertCanAccessRecipient(RecipientType recipientType, Long recipientId) {
        CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, recipientType == RecipientType.EMPLOYEE, recipientId);
    }
}
