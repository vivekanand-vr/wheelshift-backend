package com.wheelshiftpro.dto.request.notifications;

import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationFrequency;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalTime;

/**
 * Notification preference of the authenticated employee
 * ({@code PUT /api/v1/notifications/preferences/me}). The principal is taken from the JWT.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MyNotificationPreferenceRequest {

    @NotNull(message = "Event type is required")
    private NotificationEventType eventType;

    @NotNull(message = "Channel is required")
    private NotificationChannel channel;

    @Builder.Default
    private Boolean enabled = true;

    @Builder.Default
    private NotificationFrequency frequency = NotificationFrequency.IMMEDIATE;

    private LocalTime quietHoursStart;

    private LocalTime quietHoursEnd;

    /** IANA time zone of the quiet hours, e.g. {@code Asia/Kolkata}; omitted = the company default. */
    @jakarta.validation.constraints.Size(max = 64, message = "Time zone must not exceed 64 characters")
    private String timeZone;

    @Builder.Default
    private NotificationSeverity severityThreshold = NotificationSeverity.INFO;

    public NotificationPreferenceRequest toPreferenceRequest(Long employeeId) {
        return NotificationPreferenceRequest.builder()
                .principalType(PrincipalType.EMPLOYEE)
                .principalId(employeeId)
                .eventType(eventType)
                .channel(channel)
                .enabled(enabled)
                .frequency(frequency)
                .quietHoursStart(quietHoursStart)
                .quietHoursEnd(quietHoursEnd)
                .timeZone(timeZone)
                .severityThreshold(severityThreshold)
                .build();
    }
}
