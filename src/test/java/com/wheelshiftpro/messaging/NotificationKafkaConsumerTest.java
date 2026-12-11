package com.wheelshiftpro.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.JacksonConfig;
import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Issue 019: only PENDING, due jobs are delivered; quiet hours use the recipient's zone and the ALL preference;
 * failures reach the container's error handler instead of being skipped.
 */
@DisplayName("NotificationKafkaConsumer")
class NotificationKafkaConsumerTest {

    /** 17:00 UTC = 22:30 in India (UTC+05:30); the server runs in UTC. */
    private static final Instant NOW = Instant.parse("2026-12-09T17:00:00Z");
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final NotificationPreferenceRepository preferences = mock(NotificationPreferenceRepository.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final ObjectMapper mapper = new JacksonConfig().objectMapper();

    private NotificationKafkaConsumer consumer;
    private NotificationJob job;

    @BeforeEach
    void setUp() {
        consumer = new NotificationKafkaConsumer(redis, mapper, jobs, preferences, ZoneOffset.UTC,
                Clock.fixed(NOW, ZoneOffset.UTC));
        NotificationEvent event = NotificationEvent.builder().eventType(NotificationEventType.TASK_ASSIGNED).build();
        job = NotificationJob.builder().id(5L).event(event).recipientType(RecipientType.EMPLOYEE).recipientId(42L)
                .channel(NotificationChannel.IN_APP).status(NotificationStatus.PENDING).build();
        when(jobs.findById(5L)).thenReturn(Optional.of(job));
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
    }

    private NotificationJobMessage message() {
        return NotificationJobMessage.builder().jobId(5L).eventType(NotificationEventType.TASK_ASSIGNED)
                .recipientType(RecipientType.EMPLOYEE).recipientId(42L).channel(NotificationChannel.IN_APP).build();
    }

    private void consume(NotificationJobMessage message) {
        consumer.consumeInApp(message, 0, 0L, ack);
    }

    private static NotificationPreference quietHours(String zone) {
        return NotificationPreference.builder().enabled(true)
                .quietHoursStart(LocalTime.of(22, 0)).quietHoursEnd(LocalTime.of(8, 0)).timeZone(zone).build();
    }

    @Test
    @DisplayName("a PENDING job is delivered and marked SENT")
    void pending_delivered() {
        consume(message());

        verify(redis).convertAndSend(eq("notification:EMPLOYEE:42"), anyString());
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("SCHEDULED (digest) and already-SENT jobs are skipped and acknowledged")
    void nonPending_skipped() {
        for (NotificationStatus status : new NotificationStatus[]{NotificationStatus.SCHEDULED, NotificationStatus.SENT}) {
            job.setStatus(status);
            consume(message());
            assertThat(job.getStatus()).isEqualTo(status);
        }
        verifyNoInteractions(redis);
        verify(jobs, never()).save(any());
    }

    @Test
    @DisplayName("a job scheduled for later is not delivered yet")
    void futureJob_skipped() {
        job.setScheduledFor(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC).plusHours(1));

        consume(message());

        verifyNoInteractions(redis);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("a digest message is delivered as it is, without looking at its (already SENT) jobs")
    void digest_delivered() {
        job.setStatus(NotificationStatus.SENT);
        NotificationJobMessage digest = message();
        digest.setEventType(NotificationEventType.NOTIFICATION_DIGEST);

        consume(digest);

        verify(redis).convertAndSend(eq("notification:EMPLOYEE:42"), anyString());
        verify(jobs, never()).findById(any());
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("quiet hours are evaluated in the recipient's zone: 22:30 IST is quiet, rescheduled to 08:00 IST")
    void quietHours_recipientZone() {
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(),
                eq(NotificationEventType.TASK_ASSIGNED), any())).thenReturn(Optional.of(quietHours("Asia/Kolkata")));

        consume(message());

        verifyNoInteractions(redis);
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
        // 08:00 IST on 10 Dec = 02:30 UTC (the server's zone)
        assertThat(job.getScheduledFor()).isEqualTo(LocalDateTime.of(2026, 12, 10, 2, 30));
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("without a zone the company default applies (17:00 UTC is outside 22:00–08:00 UTC)")
    void quietHours_defaultZone() {
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(),
                eq(NotificationEventType.TASK_ASSIGNED), any())).thenReturn(Optional.of(quietHours(null)));

        consume(message());
        verify(redis).convertAndSend(anyString(), anyString());

        NotificationKafkaConsumer indiaDefault = new NotificationKafkaConsumer(redis, mapper, jobs, preferences, IST,
                Clock.fixed(NOW, ZoneOffset.UTC));
        job.setStatus(NotificationStatus.PENDING);
        indiaDefault.consumeInApp(message(), 0, 0L, ack);
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
    }

    @Test
    @DisplayName("quiet hours fall back to the ALL preference, like job creation")
    void quietHours_allFallback() {
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(),
                eq(NotificationEventType.ALL), any())).thenReturn(Optional.of(quietHours("Asia/Kolkata")));

        consume(message());

        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
        verifyNoInteractions(redis);
    }

    @Test
    @DisplayName("a delivery failure records FAILED (retries, last_error) and acknowledges (issue 039)")
    void failureRecorded() {
        doThrow(new IllegalStateException("redis down")).when(redis).convertAndSend(anyString(), anyString());

        consume(message());

        verify(jobs).recordFailure(eq(5L), org.mockito.ArgumentMatchers.contains("redis down"), any());
        verify(ack).acknowledge();
        verify(jobs, never()).save(any());
    }

    @Test
    @DisplayName("a job that cannot be found propagates (container retry, then dead letter)")
    void missingJob_propagates() {
        when(jobs.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> consume(message())).isInstanceOf(IllegalStateException.class);
        verify(ack, never()).acknowledge();
    }
}
