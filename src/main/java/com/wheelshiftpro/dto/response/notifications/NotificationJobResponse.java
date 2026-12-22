package com.wheelshiftpro.dto.response.notifications;

import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationJobResponse {
    
    private Long id;
    private Long eventId;
    private RecipientType recipientType;
    private Long recipientId;
    private NotificationChannel channel;
    private NotificationStatus status;
    private LocalDateTime scheduledFor;
    private String dedupKey;
    private Integer retries;
    private String lastError;
    /** When the notification was delivered (pushed); not whether it was read. */
    private LocalDateTime sentAt;
    /** When the recipient read it; null = unread. */
    private LocalDateTime readAt;
    /** {@code readAt != null}. */
    private Boolean read;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    
    // Enriched fields for IN_APP notifications
    private String title;
    private String message;
    private NotificationEventType eventType;
    private NotificationSeverity severity;
    private String entityType;
    private Long entityId;
}
