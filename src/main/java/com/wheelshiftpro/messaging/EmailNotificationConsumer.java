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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * Delivers EMAIL notification jobs (issue 025). Only a PENDING job is sent; the job then becomes SENT.
 * A mail failure increments {@code retries} and records {@code lastError}; the record is retried by the container
 * (see {@code KafkaConfig}) until {@code notification.email.max-attempts}, after which the job is marked FAILED
 * and acknowledged. A job whose recipient has no email address is FAILED at once.
 */
@Component
@Slf4j
public class EmailNotificationConsumer {

    private final NotificationJobRepository jobRepository;
    private final EmployeeRepository employeeRepository;
    private final ClientRepository clientRepository;
    private final MailService mailService;
    private final int maxAttempts;

    public EmailNotificationConsumer(NotificationJobRepository jobRepository,
                                     EmployeeRepository employeeRepository,
                                     ClientRepository clientRepository,
                                     MailService mailService,
                                     @Value("${notification.email.max-attempts:3}") int maxAttempts) {
        this.jobRepository = jobRepository;
        this.employeeRepository = employeeRepository;
        this.clientRepository = clientRepository;
        this.mailService = mailService;
        this.maxAttempts = maxAttempts;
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
            int attempts = (job.getRetries() != null ? job.getRetries() : 0) + 1;
            job.setRetries(attempts);
            job.setLastError(truncate(e.getMessage()));
            job.setUpdatedAt(LocalDateTime.now());
            if (attempts >= maxAttempts) {
                job.setStatus(NotificationStatus.FAILED);
                jobRepository.save(job);
                log.error("Email job {} failed after {} attempts: {}", job.getId(), attempts, e.getMessage());
                ack.acknowledge();
                return;
            }
            jobRepository.save(job);
            throw e; // retried by the container's error handler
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

    private void fail(NotificationJob job, String error) {
        job.setStatus(NotificationStatus.FAILED);
        job.setLastError(error);
        job.setUpdatedAt(LocalDateTime.now());
        jobRepository.save(job);
        log.warn("Email job {} failed: {}", job.getId(), error);
    }

    private static String truncate(String text) {
        return text != null && text.length() > 1000 ? text.substring(0, 1000) : text;
    }
}
