package com.wheelshiftpro.messaging;

import com.wheelshiftpro.config.KafkaConfig;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationTemplate;
import com.wheelshiftpro.repository.notifications.NotificationTemplateRepository;
import com.wheelshiftpro.service.notifications.NotificationTemplateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Publishes persisted {@link NotificationJob}s to the appropriate Kafka topic.
 * The message includes a pre-rendered title+message so consumers don't need a DB lookup.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationKafkaProducer {

    private final KafkaTemplate<String, NotificationJobMessage> kafkaTemplate;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationTemplateService templateService;
    private final com.wheelshiftpro.repository.notifications.NotificationJobRepository jobRepository;

    /**
     * Publish a notification job to Kafka on the {@code notificationExecutor} thread pool.
     * Callers invoke it only after the job row is committed ({@code NotificationServiceImpl} registers it as an
     * after-commit action), so the consumer always finds the job.
     *
     * <p>A send that fails (synchronously, or later in the send callback) marks the job FAILED with
     * {@code retries + 1} and {@code last_error}; {@code NotificationRepublishScheduler} retries it with back-off.
     * A send that never happens (executor queue full, process killed) leaves the job PENDING, and the re-publisher
     * picks it up as stuck. Nothing is lost silently (issue 037).
     */
    @Async("notificationExecutor")
    public void publishJob(NotificationJob job) {
        send(job);
    }

    /** Sends the job on the calling thread (the re-publisher uses this); failures are recorded on the job. */
    public void send(NotificationJob job) {
        String topic = resolveTopic(job);
        CompletableFuture<SendResult<String, NotificationJobMessage>> future;
        try {
            NotificationJobMessage message = buildMessage(job);
            future = kafkaTemplate.send(topic, String.valueOf(job.getRecipientId()), message);
        } catch (RuntimeException e) {
            recordFailure(job, topic, e);
            return;
        }

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                recordFailure(job, topic, ex);
            } else {
                log.debug("Published notification job {} to topic {} partition {} offset {}",
                        job.getId(), topic,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        });
    }

    private void recordFailure(NotificationJob job, String topic, Throwable ex) {
        String error = truncate("Kafka send to " + topic + " failed: " + rootMessage(ex));
        log.error("Failed to publish notification job {} to topic {}: {}", job.getId(), topic, error);
        try {
            jobRepository.recordFailure(job.getId(), error, LocalDateTime.now());
        } catch (RuntimeException e) {
            // The job stays PENDING; the re-publisher will find it as stuck
            log.error("Could not record the failure of notification job {}: {}", job.getId(), e.getMessage());
        }
    }

    /**
     * Publish a pre-built notification message (digest). Returns the send future so the caller can wait for the
     * outcome: the digest marks its jobs SENT only after the send succeeded.
     */
    public CompletableFuture<SendResult<String, NotificationJobMessage>> publishJobMessage(NotificationJobMessage message) {
        String topic = resolveTopicForChannel(message.getChannel());
        return kafkaTemplate.send(topic, String.valueOf(message.getRecipientId()), message);
    }

    public static String rootMessage(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + (root.getMessage() != null ? ": " + root.getMessage() : "");
    }

    public static String truncate(String text) {
        return text != null && text.length() > 512 ? text.substring(0, 512) : text;
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private String resolveTopic(NotificationJob job) {
        return resolveTopicForChannel(job.getChannel());
    }
    
    private String resolveTopicForChannel(com.wheelshiftpro.enums.notifications.NotificationChannel channel) {
        return switch (channel) {
            case EMAIL  -> KafkaConfig.TOPIC_EMAIL;
            case PUSH   -> KafkaConfig.TOPIC_PUSH;
            case IN_APP -> KafkaConfig.TOPIC_INAPP;
        };
    }

    private NotificationJobMessage buildMessage(NotificationJob job) {
        var event = job.getEvent();

        String title   = event.getEventType().name();
        String message = "";

        try {
            // The channel's own template, else the IN_APP one (so EMAIL works without a separate template)
            Optional<NotificationTemplate> template = templateRepository
                    .findLatestByNameAndChannelAndLocale(
                            event.getEventType().getTemplateName(), job.getChannel(), "en")
                    .or(() -> templateRepository.findLatestByNameAndChannelAndLocale(
                            event.getEventType().getTemplateName(),
                            com.wheelshiftpro.enums.notifications.NotificationChannel.IN_APP, "en"));

            if (template.isPresent()) {
                title   = template.get().getSubject();
                message = templateService.renderTemplate(template.get().getContent(), event.getPayload());
            }
        } catch (Exception e) {
            log.warn("Template render failed for job {}: {}", job.getId(), e.getMessage());
        }

        return NotificationJobMessage.builder()
                .jobId(job.getId())
                .eventId(event.getId())
                .eventType(event.getEventType())
                .entityType(event.getEntityType())
                .entityId(event.getEntityId())
                .recipientType(job.getRecipientType())
                .recipientId(job.getRecipientId())
                .channel(job.getChannel())
                .severity(event.getSeverity())
                .title(title)
                .message(message)
                .payload(event.getPayload())
                .occurredAt(event.getOccurredAt())
                .createdAt(job.getCreatedAt())
                .build();
    }
}
