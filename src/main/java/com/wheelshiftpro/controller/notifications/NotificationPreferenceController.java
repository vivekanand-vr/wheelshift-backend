package com.wheelshiftpro.controller.notifications;

import com.wheelshiftpro.dto.request.notifications.MyNotificationPreferenceRequest;
import com.wheelshiftpro.dto.request.notifications.NotificationPreferenceRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationPreferenceResponse;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.service.notifications.NotificationPreferenceService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Notification preference endpoints.
 *
 * <p>Every employee manages their own preferences via {@code /me}. The generic endpoints are
 * available to any authenticated employee but only for their own principal
 * ({@code EMPLOYEE/<own id>}); SUPER_ADMIN/ADMIN may address any principal.
 */
@RestController
@RequestMapping("/api/v1/notifications/preferences")
@RequiredArgsConstructor
@Tag(name = "Notification Preferences", description = "Notification preference management endpoints")
public class NotificationPreferenceController {

    private final NotificationPreferenceService preferenceService;

    // ── Current employee ─────────────────────────────────────────────────────

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get my preferences", description = "All notification preferences of the authenticated employee")
    public ResponseEntity<ApiResponse<List<NotificationPreferenceResponse>>> getMyPreferences() {
        List<NotificationPreferenceResponse> preferences = preferenceService.getPreferencesForPrincipal(
                PrincipalType.EMPLOYEE, CurrentEmployee.requireId());
        return ResponseEntity.ok(ApiResponse.success(preferences));
    }

    @PutMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Create or update my preference",
               description = "Upserts the authenticated employee's preference for one event type + channel")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse>> upsertMyPreference(
            @Valid @RequestBody MyNotificationPreferenceRequest request) {
        NotificationPreferenceResponse response = preferenceService.createOrUpdatePreference(
                request.toPreferenceRequest(CurrentEmployee.requireId()));
        return ResponseEntity.ok(ApiResponse.success("Preference saved", response));
    }

    // ── Generic (self, or any principal for admins) ─────────────────────────

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Create or update preference",
               description = "Non-admins may only target their own principal (EMPLOYEE/<own id>); prefer PUT /me")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse>> createOrUpdatePreference(
            @Valid @RequestBody NotificationPreferenceRequest request) {
        assertCanAccessPrincipal(request.getPrincipalType(), request.getPrincipalId());
        NotificationPreferenceResponse response = preferenceService.createOrUpdatePreference(request);
        return ResponseEntity.ok(ApiResponse.success("Preference saved", response));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get preference by ID", description = "Owner or admin only")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse>> getPreferenceById(@PathVariable Long id) {
        NotificationPreferenceResponse preference = preferenceService.getPreferenceById(id);
        assertCanAccessPrincipal(preference.getPrincipalType(), preference.getPrincipalId());
        return ResponseEntity.ok(ApiResponse.success(preference));
    }

    @GetMapping("/principal/{principalType}/{principalId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get preferences for principal", description = "Non-admins may only read their own")
    public ResponseEntity<ApiResponse<List<NotificationPreferenceResponse>>> getPreferencesForPrincipal(
            @PathVariable PrincipalType principalType,
            @PathVariable Long principalId) {
        assertCanAccessPrincipal(principalType, principalId);
        List<NotificationPreferenceResponse> preferences = preferenceService.getPreferencesForPrincipal(
                principalType, principalId);
        return ResponseEntity.ok(ApiResponse.success(preferences));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Delete preference", description = "Owner or admin only")
    public ResponseEntity<ApiResponse<Void>> deletePreference(@PathVariable Long id) {
        NotificationPreferenceResponse preference = preferenceService.getPreferenceById(id);
        assertCanAccessPrincipal(preference.getPrincipalType(), preference.getPrincipalId());
        preferenceService.deletePreference(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }

    // ── Admin ────────────────────────────────────────────────────────────────

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATIONS_ADMIN + "')")
    @Operation(summary = "Get all preferences", description = "Retrieves all notification preferences")
    public ResponseEntity<ApiResponse<PageResponse<NotificationPreferenceResponse>>> getAllPreferences(
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationPreferenceResponse> preferences = preferenceService.getAllPreferences(pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(preferences)));
    }

    private void assertCanAccessPrincipal(PrincipalType principalType, Long principalId) {
        CurrentEmployee.assertSelfOr(Perm.NOTIFICATIONS_ADMIN, principalType == PrincipalType.EMPLOYEE, principalId);
    }
}
