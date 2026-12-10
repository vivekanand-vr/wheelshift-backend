package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.messaging.NotificationJobMessage;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Scheduled job that runs every hour to pick up digest-scheduled notifications
 * and batch them together for efficient delivery.
 *
 * Groups notifications by recipient + channel and sends a single digest message
 * containing a summary of all pending notifications.
 *
 * Protected by ShedLock to ensure only one node executes in clustered deployments.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationDigestScheduler {

    private final NotificationJobRepository jobRepository;
    private final NotificationKafkaProducer kafkaProducer;

    @org.springframework.beans.factory.annotation.Value("${notification.delivery.max-attempts:4}")
    private int maxAttempts = 4;

    @org.springframework.beans.factory.annotation.Value("${notification.digest.send-timeout-seconds:30}")
    private long sendTimeoutSeconds = 30;

    @Scheduled(cron = "${notification.digest.cron:0 0 * * * *}")  // Every hour at :00
    @SchedulerLock(name = "NotificationDigestScheduler", lockAtMostFor = "55m", lockAtLeastFor = "5m")
    @Transactional(rollbackFor = Exception.class)
    public void processDigestBatch() {
        log.info("Running digest batch processor");
        
        LocalDateTime now = LocalDateTime.now();
        
        // Find all jobs scheduled for delivery now or earlier
        List<NotificationJob> dueJobs = jobRepository
            .findByStatusAndScheduledForLessThanEqual(
                NotificationStatus.SCHEDULED, 
                now
            );
        
        if (dueJobs.isEmpty()) {
            log.debug("No digest jobs due for delivery");
            return;
        }
        
        // Group by recipient + channel
        Map<String, List<NotificationJob>> grouped = dueJobs.stream()
            .collect(Collectors.groupingBy(job -> 
                job.getRecipientType() + ":" + job.getRecipientId() + ":" + job.getChannel()
            ));
        
        for (Map.Entry<String, List<NotificationJob>> entry : grouped.entrySet()) {
            try {
                sendDigest(entry.getValue());
            } catch (Exception e) {
                log.error("Failed to send digest for {}", entry.getKey(), e);
            }
        }
        
        log.info("Processed {} digest batches", grouped.size());
    }
    
    private void sendDigest(List<NotificationJob> jobs) {
        if (jobs.isEmpty()) return;
        
        NotificationJob firstJob = jobs.get(0);
        
        // Build digest message
        NotificationJobMessage digestMessage = NotificationJobMessage.builder()
            .jobId(firstJob.getId())  // Use first job ID as reference
            .eventType(NotificationEventType.NOTIFICATION_DIGEST)  // Special digest type
            .recipientType(firstJob.getRecipientType())
            .recipientId(firstJob.getRecipientId())
            .channel(firstJob.getChannel())
            .title("You have " + jobs.size() + " new notification" + (jobs.size() > 1 ? "s" : ""))
            .message(buildDigestContent(jobs))
            .payload(Map.of(
                "count", jobs.size(),
                "jobIds", jobs.stream().map(NotificationJob::getId).collect(Collectors.toList())
            ))
            .severity(NotificationSeverity.INFO)
            .occurredAt(LocalDateTime.now())
            .createdAt(LocalDateTime.now())
            .build();
        
        // Publish to Kafka and wait for the broker's answer: the jobs are SENT only if the digest really went out
        // (issue 037). On failure they stay SCHEDULED for the next run, with retries/last_error, and are
        // CANCELLED after notification.delivery.max-attempts.
        try {
            kafkaProducer.publishJobMessage(digestMessage).get(sendTimeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            String error = NotificationKafkaProducer.truncate(
                    "Digest send failed: " + NotificationKafkaProducer.rootMessage(e));
            LocalDateTime now = LocalDateTime.now();
            jobs.forEach(job -> {
                int attempts = (job.getRetries() != null ? job.getRetries() : 0) + 1;
                job.setRetries(attempts);
                job.setLastError(error);
                job.setUpdatedAt(now);
                if (attempts >= maxAttempts) {
                    job.setStatus(NotificationStatus.CANCELLED);
                }
            });
            jobRepository.saveAll(jobs);
            log.error("Digest for {}:{} not sent ({} jobs kept for the next run): {}",
                    firstJob.getRecipientType(), firstJob.getRecipientId(), jobs.size(), error);
            return;
        }

        // Mark all jobs as SENT
        LocalDateTime sentAt = LocalDateTime.now();
        jobs.forEach(job -> {
            job.setStatus(NotificationStatus.SENT);
            job.setSentAt(sentAt);
        });
        jobRepository.saveAll(jobs);
        
        log.info("Sent digest with {} notifications to {}:{}", 
            jobs.size(), firstJob.getRecipientType(), firstJob.getRecipientId());
    }
    
    private String buildDigestContent(List<NotificationJob> jobs) {
        StringBuilder sb = new StringBuilder("Your notification summary:\n\n");
        
        // Group by event type
        Map<NotificationEventType, Long> counts = jobs.stream()
            .collect(Collectors.groupingBy(
                job -> job.getEvent().getEventType(),
                Collectors.counting()
            ));
        
        counts.forEach((type, count) -> 
            sb.append("• ").append(count).append(" ").append(formatEventType(type)).append("\n")
        );
        
        return sb.toString();
    }
    
    private String formatEventType(NotificationEventType type) {
        // Convert SCREAMING_SNAKE_CASE to Title Case
        String[] words = type.name().toLowerCase().split("_");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (!result.isEmpty()) {
                result.append(" ");
            }
            if (!word.isEmpty()) {
                result.append(Character.toUpperCase(word.charAt(0)))
                      .append(word.substring(1));
            }
        }
        return result.toString();
    }
}
