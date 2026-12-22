package com.wheelshiftpro.dto.request.notifications;

import com.wheelshiftpro.enums.notifications.PushPlatform;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegisterPushDeviceRequest {

    /** Firebase Cloud Messaging registration token of this app installation. */
    @NotBlank(message = "Push token is required")
    @Size(max = 1024, message = "Push token is too long")
    private String token;

    @NotNull(message = "Platform is required")
    private PushPlatform platform;

    /** Shown in the list of devices, e.g. "Pixel 9". */
    @Size(max = 128, message = "Device name must not exceed 128 characters")
    private String deviceName;
}
