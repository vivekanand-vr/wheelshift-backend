package com.wheelshiftpro.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.KafkaConfig;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Consumes IN_APP notification jobs from Kafka and fans them out via Redis Pub/Sub
 * so every app instance can push the event to its connected SSE clients.
 *
 * <ul>
 *   <li>Only a job that is still {@code PENDING} and due is delivered: a job that was already sent, or that is
 *       {@code SCHEDULED} (digest preference, quiet hours) is acknowledged and left to
 *       {@code NotificationDigestScheduler}. Digest messages themselves ({@code NOTIFICATION_DIGEST}) are delivered
 *       as they are; their jobs were marked by the digest run.</li>
 *   <li>Quiet hours are evaluated in the recipient's time zone (the preference's {@code timeZone}, else
 *       {@code notification.default-time-zone}), using the exact event-type preference or else the {@code ALL} one,
 *       the same lookup as job creation.</li>
 *   <li>Failures are recorded, never swallowed: a failed delivery marks the job FAILED ({@code retries + 1},
 *       {@code last_error}) and {@code NotificationRepublishScheduler} retries it with back-off, ending in SENT or
 *       CANCELLED. Anything else (e.g. a job row that cannot be found) reaches the container's error handler, which
 *       retries and then dead-letters the record (see {@code KafkaConfig}).</li>
 * </ul>
 *
 * Redis channel convention: {@code notification:{RECIPIENT_TYPE}:{recipientId}}
 * e.g. {@code notification:EMPLOYEE:42}
 */
@Component
@Slf4j
public class NotificationKafkaConsumer {

    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final NotificationJobRepository jobRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final ZoneId defaultZone;
    private final Clock clock;

    @Autowired
    public NotificationKafkaConsumer(StringRedisTemplate stringRedisTemplate,
                                     ObjectMapper objectMapper,
                                     NotificationJobRepository jobRepository,
                                     NotificationPreferenceRepository preferenceRepository,
                                     @Value("${notification.default-time-zone:UTC}") String defaultTimeZone) {
        this(stringRedisTemplate, objectMapper, jobRepository, preferenceRepository,
                ZoneId.of(defaultTimeZone), Clock.systemDefaultZone());
    }

    /** For tests: a fixed default zone and clock. The clock's zone is the zone stored dates are in (the JVM's). */
    NotificationKafkaConsumer(StringRedisTemplate stringRedisTemplate,
                              ObjectMapper objectMapper,
                              NotificationJobRepository jobRepository,
                              NotificationPreferenceRepository preferenceRepository,
                              ZoneId defaultZone,
                              Clock clock) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.objectMapper = objectMapper;
        this.jobRepository = jobRepository;
        this.preferenceRepository = preferenceRepository;
        this.defaultZone = defaultZone;
        this.clock = clock;
    }

    @KafkaListener(
            topics     = KafkaConfig.TOPIC_INAPP,
            groupId    = KafkaConfig.GROUP_INAPP,
            containerFactory = "notificationKafkaListenerContainerFactory"
    )
    public void consumeInApp(
            NotificationJobMessage message,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET)             long offset,
            Acknowledgment ack) {

        log.debug("Consuming IN_APP job {} from partition {} offset {}", message.getJobId(), partition, offset);

        // A digest bundles jobs the digest run already marked SENT: deliver it as it is
        if (message.getEventType() == NotificationEventType.NOTIFICATION_DIGEST) {
            deliver(message);
            ack.acknowledge();
            return;
        }

        // 1. FETCH JOB FROM DB (to get latest status). Missing → exception → retried, then dead-lettered.
        NotificationJob job = jobRepository.findById(message.getJobId())
                .orElseThrow(() -> new IllegalStateException("Job not found: " + message.getJobId()));

        // 2. ONLY PENDING, DUE JOBS ARE DELIVERED HERE
        LocalDateTime now = LocalDateTime.now(clock);
        if (job.getStatus() != NotificationStatus.PENDING) {
            log.debug("Job {} is {} — not delivered by the consumer", job.getId(), job.getStatus());
            ack.acknowledge();
            return;
        }
        if (job.getScheduledFor() != null && job.getScheduledFor().isAfter(now)) {
            log.debug("Job {} is scheduled for {} — not delivered yet", job.getId(), job.getScheduledFor());
            ack.acknowledge();
            return;
        }

        // 3. CHECK QUIET HOURS (recipient's zone; exact event type, else the ALL preference)
        NotificationPreference preference = findPreference(job);
        if (preference != null && isInQuietHours(preference)) {
            LocalDateTime rescheduleFor = calculateQuietHoursEnd(preference);
            job.setScheduledFor(rescheduleFor);
            job.setStatus(NotificationStatus.SCHEDULED);
            jobRepository.save(job);

            log.info("Job {} in quiet hours, rescheduled for {}", job.getId(), rescheduleFor);

            // The digest run picks it up after the quiet hours
            ack.acknowledge();
            return;
        }

        // 4. DELIVER NOTIFICATION. A failure marks the job FAILED (retries + 1, last_error) and the re-publisher
        //    retries it with back-off until it is SENT or CANCELLED (issue 039).
        try {
            if (!deliver(message)) {
                ack.acknowledge(); // not serialisable: retrying cannot help
                return;
            }
        } catch (RuntimeException e) {
            log.error("Delivery of notification job {} failed: {}", job.getId(), e.getMessage());
            jobRepository.recordFailure(job.getId(),
                    NotificationKafkaProducer.truncate("Delivery failed: " + NotificationKafkaProducer.rootMessage(e)),
                    LocalDateTime.now(clock));
            ack.acknowledge();
            return;
        }

        // 5. UPDATE JOB STATUS
        job.setStatus(NotificationStatus.SENT);
        job.setSentAt(LocalDateTime.now(clock));
        jobRepository.save(job);

        ack.acknowledge();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /**
     * Publishes the message to the recipient's Redis channel.
     *
     * @return false when the message cannot be serialised (logged; retrying would not help). Any other failure
     *         propagates, so the container retries the record.
     */
    private boolean deliver(NotificationJobMessage message) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize notification job {} for Redis: {}", message.getJobId(), e.getMessage());
            return false;
        }
        String channel = redisChannel(message);
        stringRedisTemplate.convertAndSend(channel, payload);
        log.debug("Published notification job {} to Redis channel {}", message.getJobId(), channel);
        return true;
    }

    private NotificationPreference findPreference(NotificationJob job) {
        PrincipalType principalType = toPrincipalType(job.getRecipientType());
        return preferenceRepository
                .findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        principalType, job.getRecipientId(), job.getEvent().getEventType(), job.getChannel())
                .or(() -> preferenceRepository.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(
                        principalType, job.getRecipientId(), NotificationEventType.ALL, job.getChannel()))
                .orElse(null);
    }

    private String redisChannel(NotificationJobMessage msg) {
        return "notification:" + msg.getRecipientType().name() + ":" + msg.getRecipientId();
    }

    private PrincipalType toPrincipalType(RecipientType recipientType) {
        return switch (recipientType) {
            case EMPLOYEE -> PrincipalType.EMPLOYEE;
            case CLIENT -> PrincipalType.CLIENT;
            case ROLE -> PrincipalType.ROLE;
        };
    }

    /** The recipient's zone: the preference's, else the company default. An unknown id falls back too. */
    private ZoneId zoneOf(NotificationPreference preference) {
        if (preference.getTimeZone() != null && !preference.getTimeZone().isBlank()) {
            try {
                return ZoneId.of(preference.getTimeZone());
            } catch (DateTimeException e) {
                log.warn("Unknown time zone '{}' on preference {}; using {}", preference.getTimeZone(),
                        preference.getId(), defaultZone);
            }
        }
        return defaultZone;
    }

    boolean isInQuietHours(NotificationPreference preference) {
        LocalTime start = preference.getQuietHoursStart();
        LocalTime end = preference.getQuietHoursEnd();
        if (start == null || end == null || start.equals(end)) {
            return false;
        }

        LocalTime now = ZonedDateTime.now(clock).withZoneSameInstant(zoneOf(preference)).toLocalTime();

        // [start, end); overnight quiet hours (e.g. 22:00 - 08:00) wrap around midnight
        if (start.isAfter(end)) {
            return !now.isBefore(start) || now.isBefore(end);
        }
        return !now.isBefore(start) && now.isBefore(end);
    }

    /** The next end of the quiet hours, in the recipient's zone, as a server-local date-time (how jobs store it). */
    LocalDateTime calculateQuietHoursEnd(NotificationPreference preference) {
        ZoneId zone = zoneOf(preference);
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        ZonedDateTime end = now.toLocalDate().atTime(preference.getQuietHoursEnd()).atZone(zone);
        if (!end.isAfter(now)) {
            end = end.plusDays(1);
        }
        return LocalDateTime.ofInstant(end.toInstant(), clock.getZone());
    }
}
