package com.wheelshiftpro.entity.notifications;

import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationStatus;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "notification_jobs")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationJob {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    // Eager: the Kafka consumers and the re-publisher read the event outside a transaction
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "event_id", nullable = false)
    private NotificationEvent event;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "recipient_type", nullable = false)
    private RecipientType recipientType;
    
    @Column(name = "recipient_id")
    private Long recipientId;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false)
    private NotificationChannel channel;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    @Builder.Default
    private NotificationStatus status = NotificationStatus.PENDING;
    
    @Column(name = "scheduled_for")
    private LocalDateTime scheduledFor;
    
    @Column(name = "dedup_key", length = 128, unique = true)
    private String dedupKey;
    
    @Column(name = "retries")
    @Builder.Default
    private Integer retries = 0;
    
    @Column(name = "last_error", length = 512)
    private String lastError;
    
    /** When the job was delivered (pushed to the recipient); delivery state only, not read state. */
    /**
     * When the job was last handed to Kafka by the re-publisher (V42); NULL = only the first publish after commit.
     * Used to find jobs stuck in PENDING (issue 037).
     */
    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    /** When the recipient read the notification; {@code null} = unread. */
    @Column(name = "read_at")
    private LocalDateTime readAt;
    
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
    
    @Column(name = "updated_at")
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
    
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
