package com.wheelshiftpro.controller.notifications;

import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.request.notifications.NotificationPreferenceRequest;
import com.wheelshiftpro.dto.response.notifications.NotificationPreferenceResponse;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.service.notifications.NotificationPreferenceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications/preferences")
@RequiredArgsConstructor
@Tag(name = "Notification Preferences", description = "Notification preference management endpoints")
public class NotificationPreferenceController {
    
    private final NotificationPreferenceService preferenceService;
    
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'EMPLOYEE')")
    @Operation(summary = "Create or update preference", description = "Creates or updates a notification preference")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse>> createOrUpdatePreference(
            @Valid @RequestBody NotificationPreferenceRequest request) {
        NotificationPreferenceResponse response = preferenceService.createOrUpdatePreference(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }
    
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'EMPLOYEE')")
    @Operation(summary = "Get preference by ID", description = "Retrieves a notification preference by ID")
    public ResponseEntity<ApiResponse<NotificationPreferenceResponse>> getPreferenceById(@PathVariable Long id) {
        NotificationPreferenceResponse preference = preferenceService.getPreferenceById(id);
        return ResponseEntity.ok(ApiResponse.success(preference));
    }
    
    @GetMapping("/principal/{principalType}/{principalId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'EMPLOYEE')")
    @Operation(summary = "Get preferences for principal", description = "Retrieves all notification preferences for a principal")
    public ResponseEntity<ApiResponse<List<NotificationPreferenceResponse>>> getPreferencesForPrincipal(
            @PathVariable PrincipalType principalType,
            @PathVariable Long principalId) {
        List<NotificationPreferenceResponse> preferences = preferenceService.getPreferencesForPrincipal(
                principalType, principalId);
        return ResponseEntity.ok(ApiResponse.success(preferences));
    }
    
    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Get all preferences", description = "Retrieves all notification preferences")
    public ResponseEntity<ApiResponse<PageResponse<NotificationPreferenceResponse>>> getAllPreferences(
            @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationPreferenceResponse> preferences = preferenceService.getAllPreferences(pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(preferences)));
    }
    
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Delete preference", description = "Deletes a notification preference")
    public ResponseEntity<ApiResponse<Void>> deletePreference(@PathVariable Long id) {
        preferenceService.deletePreference(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }
}
