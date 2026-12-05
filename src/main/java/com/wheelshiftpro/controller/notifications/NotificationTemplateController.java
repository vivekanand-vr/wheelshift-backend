package com.wheelshiftpro.controller.notifications;

import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.request.notifications.NotificationTemplateRequest;
import com.wheelshiftpro.dto.response.notifications.NotificationTemplateResponse;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.notifications.NotificationTemplateService;
import com.wheelshiftpro.security.Perm;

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
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications/templates")
@RequiredArgsConstructor
@Tag(name = "Notification Templates", description = "Notification template management endpoints")
public class NotificationTemplateController {
    
    private final NotificationTemplateService templateService;
    
    @PostMapping
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_WRITE + "')")
    @Operation(summary = "Create template", description = "Creates a new notification template")
    public ResponseEntity<ApiResponse<NotificationTemplateResponse>> createTemplate(
            @Valid @RequestBody NotificationTemplateRequest request,
            Authentication authentication) {
        EmployeeUserDetails userDetails = (EmployeeUserDetails) authentication.getPrincipal();
        Long employeeId = userDetails.getId();
        NotificationTemplateResponse response = templateService.createTemplate(request, employeeId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }
    
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_READ + "')")
    @Operation(summary = "Get template by ID", description = "Retrieves a notification template by ID")
    public ResponseEntity<ApiResponse<NotificationTemplateResponse>> getTemplateById(@PathVariable Long id) {
        NotificationTemplateResponse template = templateService.getTemplateById(id);
        return ResponseEntity.ok(ApiResponse.success(template));
    }
    
    @GetMapping("/latest")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_READ + "')")
    @Operation(summary = "Get latest template", description = "Retrieves the latest version of a template")
    public ResponseEntity<ApiResponse<NotificationTemplateResponse>> getLatestTemplate(
            @RequestParam String name,
            @RequestParam NotificationChannel channel,
            @RequestParam(defaultValue = "en") String locale) {
        NotificationTemplateResponse template = templateService.getLatestTemplate(name, channel, locale);
        return ResponseEntity.ok(ApiResponse.success(template));
    }
    
    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_READ + "')")
    @Operation(summary = "Get all templates", description = "Retrieves all notification templates")
    public ResponseEntity<ApiResponse<PageResponse<NotificationTemplateResponse>>> getAllTemplates(
            @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationTemplateResponse> templates = templateService.getAllTemplates(pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(templates)));
    }
    
    @GetMapping("/channel/{channel}")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_READ + "')")
    @Operation(summary = "Get templates by channel", description = "Retrieves templates for a specific channel")
    public ResponseEntity<ApiResponse<PageResponse<NotificationTemplateResponse>>> getTemplatesByChannel(
            @PathVariable NotificationChannel channel,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<NotificationTemplateResponse> templates = templateService.getTemplatesByChannel(channel, pageable);
        return ResponseEntity.ok(ApiResponse.success(PageResponse.from(templates)));
    }
    
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_WRITE + "')")
    @Operation(summary = "Update template", description = "Updates a notification template")
    public ResponseEntity<ApiResponse<NotificationTemplateResponse>> updateTemplate(
            @PathVariable Long id,
            @Valid @RequestBody NotificationTemplateRequest request) {
        NotificationTemplateResponse template = templateService.updateTemplate(id, request);
        return ResponseEntity.ok(ApiResponse.success(template));
    }
    
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.NOTIFICATION_TEMPLATES_DELETE + "')")
    @Operation(summary = "Delete template", description = "Deletes a notification template")
    public ResponseEntity<ApiResponse<Void>> deleteTemplate(@PathVariable Long id) {
        templateService.deleteTemplate(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }
}
