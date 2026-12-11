package com.wheelshiftpro.dto.response.notifications;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationStatsResponse {
    
    private Long totalNotifications;
    private Long unreadNotifications;
    private Long pendingNotifications;
    private Long sentNotifications;
    /** Delivery failed; will be retried (issue 039). */
    private Long failedNotifications;
    /** Delivery gave up after the maximum retries. */
    private Long cancelledNotifications;
}
