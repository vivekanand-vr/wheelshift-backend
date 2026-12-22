package com.wheelshiftpro.dto.response.notifications;

import com.wheelshiftpro.enums.notifications.PushPlatform;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** A phone that receives push notifications. The push token itself is never returned. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PushDeviceResponse {

    private Long id;
    private PushPlatform platform;
    private String deviceName;
    private LocalDateTime registeredAt;
}
