package com.wheelshiftpro.controller.notifications;

import com.wheelshiftpro.dto.request.notifications.RegisterPushDeviceRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.notifications.PushDeviceResponse;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.service.notifications.PushDeviceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The signed-in employee's phones for push notifications. */
@RestController
@RequestMapping("/api/v1/notifications/me/devices")
@RequiredArgsConstructor
@Tag(name = "Push Devices", description = "Phones that receive the current employee's push notifications")
public class PushDeviceController {

    private final PushDeviceService pushDeviceService;

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Register this phone",
            description = "Call after every sign-in, on app start, after a password change and whenever Firebase issues "
                    + "a new token. Registering the same token again only refreshes it.")
    public ResponseEntity<ApiResponse<PushDeviceResponse>> registerDevice(
            @Valid @RequestBody RegisterPushDeviceRequest request) {
        PushDeviceResponse device = pushDeviceService.register(CurrentEmployee.requireId(), request);
        return ResponseEntity.ok(ApiResponse.success("Device registered", device));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List my phones", description = "Phones that currently receive push notifications, newest first")
    public ResponseEntity<ApiResponse<List<PushDeviceResponse>>> getMyDevices() {
        return ResponseEntity.ok(ApiResponse.success(pushDeviceService.getDevices(CurrentEmployee.requireId())));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Stop push notifications on one of my phones")
    public ResponseEntity<ApiResponse<Void>> unregisterDevice(@PathVariable Long id) {
        pushDeviceService.unregister(CurrentEmployee.requireId(), id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Device removed", null));
    }
}
