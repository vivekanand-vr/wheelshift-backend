package com.wheelshiftpro.messaging;

import com.wheelshiftpro.config.KafkaConfig;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.entity.notifications.PushDevice;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import com.wheelshiftpro.repository.notifications.PushDeviceRepository;
import com.wheelshiftpro.service.push.PushDeliveryException;
import com.wheelshiftpro.service.push.PushSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends PUSH jobs to every phone of the employee. The same rules as for the other channels: only a PENDING, due job
 * is sent, quiet hours postpone it, and a failure marks it FAILED for {@code NotificationRepublishScheduler} to
 * retry. The job counts as SENT once one phone got it; phones whose token is gone are forgotten.
 */
@Component
@Slf4j
public class PushNotificationConsumer {

    private final NotificationJobRepository jobRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final PushDeviceRepository deviceRepository;
    private final PushSender pushSender;
    private final QuietHours quietHours;
    private final Clock clock;

    @Autowired
    public PushNotificationConsumer(NotificationJobRepository jobRepository,
                                    NotificationPreferenceRepository preferenceRepository,
                                    PushDeviceRepository deviceRepository,
                                    PushSender pushSender,
                                    @Value("${notification.default-time-zone:UTC}") String defaultTimeZone) {
        this(jobRepository, preferenceRepository, deviceRepository, pushSender, ZoneId.of(defaultTimeZone),
                Clock.systemDefaultZone());
    }

    PushNotificationConsumer(NotificationJobRepository jobRepository,
                             NotificationPreferenceRepository preferenceRepository,
                             PushDeviceRepository deviceRepository,
                             PushSender pushSender, ZoneId defaultZone, Clock clock) {
        this.jobRepository = jobRepository;
        this.preferenceRepository = preferenceRepository;
        this.deviceRepository = deviceRepository;
        this.pushSender = pushSender;
        this.quietHours = new QuietHours(defaultZone, clock);
        this.clock = clock;
    }

    @KafkaListener(
            topics = KafkaConfig.TOPIC_PUSH,
            groupId = KafkaConfig.GROUP_PUSH,
            containerFactory = "notificationKafkaListenerContainerFactory"
    )
    public void consumePush(NotificationJobMessage message, Acknowledgment ack) {
        // A digest bundles jobs the digest run already marked SENT: send it as it is
        if (message.getEventType() == NotificationEventType.NOTIFICATION_DIGEST) {
            sendToAll(devicesOf(message.getRecipientType(), message.getRecipientId()), message); // failure → container retry
            ack.acknowledge();
            return;
        }

        NotificationJob job = jobRepository.findById(message.getJobId())
                .orElseThrow(() -> new IllegalStateException("Job not found: " + message.getJobId()));
        LocalDateTime now = LocalDateTime.now(clock);
        if (job.getStatus() != NotificationStatus.PENDING
                || (job.getScheduledFor() != null && job.getScheduledFor().isAfter(now))) {
            ack.acknowledge();
            return;
        }

        NotificationPreference preference = findPreference(job, message.getEventType());
        if (preference != null && quietHours.isActive(preference)) {
            job.setScheduledFor(quietHours.end(preference));
            job.setStatus(NotificationStatus.SCHEDULED);
            jobRepository.save(job);
            ack.acknowledge();
            return;
        }

        List<PushDevice> devices = devicesOf(job.getRecipientType(), job.getRecipientId());
        try {
            if (sendToAll(devices, message) > 0) {
                job.setStatus(NotificationStatus.SENT);
                job.setSentAt(LocalDateTime.now(clock));
            } else {
                job.setStatus(NotificationStatus.CANCELLED);
                job.setLastError("No phone is registered for push notifications");
            }
            jobRepository.save(job);
        } catch (PushDeliveryException e) {
            log.error("Push job {} failed: {}", job.getId(), e.getMessage());
            jobRepository.recordFailure(job.getId(),
                    NotificationKafkaProducer.truncate("Push failed: " + e.getMessage()), LocalDateTime.now(clock));
        }
        ack.acknowledge();
    }

    /**
     * @return how many phones got the notification
     * @throws PushDeliveryException when no phone got it and at least one send failed
     */
    private int sendToAll(List<PushDevice> devices, NotificationJobMessage message) {
        String title = message.getTitle() != null && !message.getTitle().isBlank()
                ? message.getTitle() : String.valueOf(message.getEventType());
        String body = message.getMessage() != null ? message.getMessage() : "";
        Map<String, String> data = data(message);
        int delivered = 0;
        PushDeliveryException failure = null;
        for (PushDevice device : devices) {
            try {
                if (pushSender.send(device.getToken(), title, body, data) == PushSender.Result.DELIVERED) {
                    delivered++;
                } else {
                    deviceRepository.deleteByTokenHash(device.getTokenHash());
                    log.info("Push device {} no longer exists; removed", device.getId());
                }
            } catch (PushDeliveryException e) {
                log.warn("Push to device {} failed: {}", device.getId(), e.getMessage());
                failure = e;
            }
        }
        if (delivered == 0 && failure != null) {
            throw failure;
        }
        return delivered;
    }

    /** What the app needs to open the right record and to mark the notification as read. */
    private static Map<String, String> data(NotificationJobMessage message) {
        Map<String, String> data = new HashMap<>();
        data.put("notificationId", String.valueOf(message.getJobId()));
        data.put("eventType", String.valueOf(message.getEventType()));
        if (message.getEntityType() != null) {
            data.put("entityType", message.getEntityType());
        }
        if (message.getEntityId() != null) {
            data.put("entityId", String.valueOf(message.getEntityId()));
        }
        if (message.getSeverity() != null) {
            data.put("severity", message.getSeverity().name());
        }
        return data;
    }

    private List<PushDevice> devicesOf(RecipientType type, Long id) {
        return type == RecipientType.EMPLOYEE ? deviceRepository.findReachable(id) : List.of();
    }

    private NotificationPreference findPreference(NotificationJob job, NotificationEventType eventType) {
        if (job.getRecipientType() != RecipientType.EMPLOYEE) {
            return null;
        }
        return preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        PrincipalType.EMPLOYEE, job.getRecipientId(), eventType, NotificationChannel.PUSH)
                .or(() -> preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        PrincipalType.EMPLOYEE, job.getRecipientId(), NotificationEventType.ALL, NotificationChannel.PUSH))
                .orElse(null);
    }
}
