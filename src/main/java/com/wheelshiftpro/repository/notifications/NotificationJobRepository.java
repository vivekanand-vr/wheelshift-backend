package com.wheelshiftpro.repository.notifications;

import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationJobRepository extends JpaRepository<NotificationJob, Long> {
    
    Optional<NotificationJob> findByDedupKey(String dedupKey);
    
    Page<NotificationJob> findByRecipientTypeAndRecipientIdOrderByCreatedAtDesc(
            RecipientType recipientType, Long recipientId, Pageable pageable);
    
    Page<NotificationJob> findByRecipientTypeAndRecipientIdAndChannelOrderByCreatedAtDesc(
            RecipientType recipientType, Long recipientId, NotificationChannel channel, Pageable pageable);
    
    List<NotificationJob> findByStatusAndScheduledForBefore(
            NotificationStatus status, LocalDateTime scheduledFor);
    
    @Query("SELECT j FROM NotificationJob j WHERE j.recipientType = :recipientType " +
           "AND j.recipientId = :recipientId AND j.channel = :channel " +
           "AND j.status IN :statuses ORDER BY j.createdAt DESC")
    Page<NotificationJob> findByRecipientAndChannelAndStatusIn(
            @Param("recipientType") RecipientType recipientType,
            @Param("recipientId") Long recipientId,
            @Param("channel") NotificationChannel channel,
            @Param("statuses") List<NotificationStatus> statuses,
            Pageable pageable);
    
    Long countByRecipientTypeAndRecipientIdAndStatus(
            RecipientType recipientType, Long recipientId, NotificationStatus status);
    
    boolean existsByDedupKey(String dedupKey);
    
    List<NotificationJob> findByStatusAndScheduledForLessThanEqual(
            NotificationStatus status, LocalDateTime scheduledFor);
    
    @Query("SELECT COUNT(j) FROM NotificationJob j WHERE j.recipientType = :recipientType " +
           "AND j.recipientId = :recipientId AND j.channel = :channel AND j.readAt IS NULL")
    Long countUnreadNotifications(
            @Param("recipientType") RecipientType recipientType,
            @Param("recipientId") Long recipientId,
            @Param("channel") NotificationChannel channel);

    /** Marks every unread job of the recipient on the channel as read; returns how many were updated. */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE NotificationJob j SET j.readAt = :readAt WHERE j.recipientType = :recipientType " +
           "AND j.recipientId = :recipientId AND j.channel = :channel AND j.readAt IS NULL")
    int markAllRead(
            @Param("recipientType") RecipientType recipientType,
            @Param("recipientId") Long recipientId,
            @Param("channel") NotificationChannel channel,
            @Param("readAt") LocalDateTime readAt);

    // ── Delivery failures and re-publishing (issues 037 / 039) ──────────────────

    long countByRecipientTypeAndRecipientId(RecipientType recipientType, Long recipientId);

    /**
     * Records a failed delivery attempt in its own transaction: PENDING → FAILED, {@code retries + 1},
     * {@code last_error}. Jobs no longer PENDING (already sent, rescheduled) are left alone.
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    @Query("UPDATE NotificationJob j SET j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.FAILED, "
            + "j.retries = COALESCE(j.retries, 0) + 1, j.lastError = :error, j.updatedAt = :now "
            + "WHERE j.id = :id AND j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.PENDING")
    int recordFailure(@Param("id") Long id, @Param("error") String error, @Param("now") LocalDateTime now);

    /** FAILED jobs that may be tried again: fewer than {@code maxRetries} attempts. */
    @Query("SELECT j FROM NotificationJob j WHERE j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.FAILED "
            + "AND COALESCE(j.retries, 0) < :maxRetries ORDER BY j.updatedAt")
    List<NotificationJob> findRetryableFailures(@Param("maxRetries") int maxRetries, Pageable pageable);

    /** FAILED jobs that used up their attempts (to be CANCELLED). */
    @Query("SELECT j FROM NotificationJob j WHERE j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.FAILED "
            + "AND COALESCE(j.retries, 0) >= :maxRetries")
    List<NotificationJob> findExhaustedFailures(@Param("maxRetries") int maxRetries, Pageable pageable);

    /**
     * PENDING jobs that are due but have not been delivered since {@code before}: their first publish or last
     * re-publish was lost (Kafka down, process killed with sends queued) or the consumer is not keeping up.
     */
    @Query("SELECT j FROM NotificationJob j WHERE j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.PENDING "
            + "AND COALESCE(j.lastAttemptAt, j.createdAt) < :before "
            + "AND (j.scheduledFor IS NULL OR j.scheduledFor <= :now) ORDER BY j.createdAt")
    List<NotificationJob> findStuckPending(@Param("before") LocalDateTime before, @Param("now") LocalDateTime now,
                                           Pageable pageable);

    /** PENDING jobs created before {@code before} (the "stuck pending" metric). */
    @Query("SELECT COUNT(j) FROM NotificationJob j WHERE j.status = com.wheelshiftpro.enums.notifications.NotificationStatus.PENDING "
            + "AND j.createdAt < :before AND (j.scheduledFor IS NULL OR j.scheduledFor <= :before)")
    long countPendingCreatedBefore(@Param("before") LocalDateTime before);
}
