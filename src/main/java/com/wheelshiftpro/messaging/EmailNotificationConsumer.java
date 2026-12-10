package com.wheelshiftpro.messaging;

import com.wheelshiftpro.config.KafkaConfig;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.service.mail.MailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * Delivers EMAIL notification jobs (issue 025). Only a PENDING job is sent; the job then becomes SENT.
 * A mail failure marks the job FAILED ({@code retries + 1}, {@code last_error}); {@code NotificationRepublishScheduler}
 * retries it with back-off and cancels it after {@code notification.delivery.max-attempts} (issues 037 / 039).
 * A job whose recipient has no email address cannot succeed and is CANCELLED at once.
 */
@Component
@Slf4j
public class EmailNotificationConsumer {

    private final NotificationJobRepository jobRepository;
    private final EmployeeRepository employeeRepository;
    private final ClientRepository clientRepository;
    private final MailService mailService;

    public EmailNotificationConsumer(NotificationJobRepository jobRepository,
                                     EmployeeRepository employeeRepository,
                                     ClientRepository clientRepository,
                                     MailService mailService) {
        this.jobRepository = jobRepository;
        this.employeeRepository = employeeRepository;
        this.clientRepository = clientRepository;
        this.mailService = mailService;
    }

    @KafkaListener(
            topics = KafkaConfig.TOPIC_EMAIL,
            groupId = KafkaConfig.GROUP_EMAIL,
            containerFactory = "notificationKafkaListenerContainerFactory"
    )
    public void consumeEmail(NotificationJobMessage message, Acknowledgment ack) {
        // A digest bundles jobs the digest run already marked SENT: send it as it is
        if (message.getEventType() == com.wheelshiftpro.enums.notifications.NotificationEventType.NOTIFICATION_DIGEST) {
            String to = emailOf(message.getRecipientType(), message.getRecipientId());
            if (StringUtils.hasText(to)) {
                mailService.send(to, message.getTitle(), message.getMessage()); // failure → container retry
            }
            ack.acknowledge();
            return;
        }

        NotificationJob job = jobRepository.findById(message.getJobId())
                .orElseThrow(() -> new IllegalStateException("Job not found: " + message.getJobId()));

        if (job.getStatus() != NotificationStatus.PENDING
                || (job.getScheduledFor() != null && job.getScheduledFor().isAfter(LocalDateTime.now()))) {
            ack.acknowledge();
            return;
        }

        String address = emailOf(job.getRecipientType(), job.getRecipientId());
        if (!StringUtils.hasText(address)) {
            fail(job, "Recipient " + job.getRecipientType() + " " + job.getRecipientId() + " has no email address");
            ack.acknowledge();
            return;
        }

        String subject = StringUtils.hasText(message.getTitle()) ? message.getTitle()
                : String.valueOf(message.getEventType());
        String body = StringUtils.hasText(message.getMessage()) ? message.getMessage() : subject;

        try {
            mailService.send(address, subject, body);
        } catch (MailException e) {
            // FAILED with retries + 1; NotificationRepublishScheduler retries it with back-off, then CANCELLED
            log.error("Email job {} failed: {}", job.getId(), e.getMessage());
            jobRepository.recordFailure(job.getId(), truncate("Mail send failed: " + e.getMessage()), LocalDateTime.now());
            ack.acknowledge();
            return;
        }

        job.setStatus(NotificationStatus.SENT);
        job.setSentAt(LocalDateTime.now());
        job.setUpdatedAt(LocalDateTime.now());
        jobRepository.save(job);
        ack.acknowledge();
    }

    private String emailOf(RecipientType type, Long id) {
        return switch (type) {
            case EMPLOYEE -> employeeRepository.findById(id).map(e -> e.getEmail()).orElse(null);
            case CLIENT -> clientRepository.findById(id).map(c -> c.getEmail()).orElse(null);
            case ROLE -> null;
        };
    }

    /** A failure that retrying cannot fix: CANCELLED at once. */
    private void fail(NotificationJob job, String error) {
        job.setStatus(NotificationStatus.CANCELLED);
        job.setLastError(error);
        job.setUpdatedAt(LocalDateTime.now());
        jobRepository.save(job);
        log.warn("Email job {} failed: {}", job.getId(), error);
    }

    private static String truncate(String text) {
        return text != null && text.length() > 1000 ? text.substring(0, 1000) : text;
    }
}
