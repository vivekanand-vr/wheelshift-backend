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

    /**
     * Publish a notification job to Kafka on the {@code notificationExecutor} thread pool.
     * Callers invoke it only after the job row is committed ({@code NotificationServiceImpl} registers it as an
     * after-commit action), so the consumer always finds the job.
     */
    @Async("notificationExecutor")
    public void publishJob(NotificationJob job) {
        String topic = resolveTopic(job);
        NotificationJobMessage message = buildMessage(job);

        CompletableFuture<SendResult<String, NotificationJobMessage>> future =
                kafkaTemplate.send(topic, String.valueOf(job.getRecipientId()), message);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish notification job {} to topic {}: {}",
                        job.getId(), topic, ex.getMessage());
            } else {
                log.debug("Published notification job {} to topic {} partition {} offset {}",
                        job.getId(), topic,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        });
    }
    
    /**
     * Publish a pre-built notification message to Kafka.
     * Used for digest notifications and other custom messages.
     */
    @Async("notificationExecutor")
    public void publishJobMessage(NotificationJobMessage message) {
        String topic = resolveTopicForChannel(message.getChannel());

        CompletableFuture<SendResult<String, NotificationJobMessage>> future =
                kafkaTemplate.send(topic, String.valueOf(message.getRecipientId()), message);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish notification message {} to topic {}: {}",
                        message.getJobId(), topic, ex.getMessage());
            } else {
                log.debug("Published notification message {} to topic {} partition {} offset {}",
                        message.getJobId(), topic,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        });
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private String resolveTopic(NotificationJob job) {
        return resolveTopicForChannel(job.getChannel());
    }
    
    private String resolveTopicForChannel(com.wheelshiftpro.enums.notifications.NotificationChannel channel) {
        return switch (channel) {
            case EMAIL  -> KafkaConfig.TOPIC_EMAIL;
            default     -> KafkaConfig.TOPIC_INAPP;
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
