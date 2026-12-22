package com.wheelshiftpro.messaging;

import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.entity.notifications.NotificationPreference;
import com.wheelshiftpro.entity.notifications.PushDevice;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import com.wheelshiftpro.repository.notifications.PushDeviceRepository;
import com.wheelshiftpro.service.push.PushDeliveryException;
import com.wheelshiftpro.service.push.PushSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("PushNotificationConsumer")
class PushNotificationConsumerTest {

    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final NotificationPreferenceRepository preferences = mock(NotificationPreferenceRepository.class);
    private final PushDeviceRepository devices = mock(PushDeviceRepository.class);
    private final PushSender sender = mock(PushSender.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final Clock clock = Clock.fixed(Instant.parse("2027-01-10T23:00:00Z"), ZoneOffset.UTC);
    private final PushNotificationConsumer consumer =
            new PushNotificationConsumer(jobs, preferences, devices, sender, ZoneOffset.UTC, clock);
    private NotificationJob job;

    @BeforeEach
    void setUp() {
        job = NotificationJob.builder().id(5L).recipientType(RecipientType.EMPLOYEE).recipientId(42L)
                .channel(NotificationChannel.PUSH).status(NotificationStatus.PENDING).retries(0).build();
        when(jobs.findById(5L)).thenReturn(Optional.of(job));
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(devices.findReachable(42L)).thenReturn(List.of(device("a"), device("b")));
        when(sender.send(any(), any(), any(), any())).thenReturn(PushSender.Result.DELIVERED);
    }

    private static PushDevice device(String token) {
        return PushDevice.builder().id(1L).token(token).tokenHash("hash-" + token).build();
    }

    private static NotificationJobMessage message(NotificationEventType type) {
        return NotificationJobMessage.builder().jobId(5L).eventType(type).recipientType(RecipientType.EMPLOYEE)
                .recipientId(42L).channel(NotificationChannel.PUSH).entityType("Inquiry").entityId(9L)
                .title("New lead").message("Lead #9").build();
    }

    @Test
    @DisplayName("sends to every phone, with the data the app needs to open the record")
    void sent() {
        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);

        Map<String, String> data = Map.of("notificationId", "5", "eventType", "INQUIRY_ASSIGNED",
                "entityType", "Inquiry", "entityId", "9");
        verify(sender).send("a", "New lead", "Lead #9", data);
        verify(sender).send("b", "New lead", "Lead #9", data);
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("a phone whose token is gone is forgotten; without any phone left the job is CANCELLED")
    void tokenGone() {
        when(sender.send(any(), any(), any(), any())).thenReturn(PushSender.Result.TOKEN_GONE);

        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);

        verify(devices).deleteByTokenHash("hash-a");
        verify(devices).deleteByTokenHash("hash-b");
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.CANCELLED);
    }

    @Test
    @DisplayName("one phone reached is enough; a failure on all of them is recorded for the retry")
    void failures() {
        when(sender.send(eq("a"), any(), any(), any())).thenThrow(new PushDeliveryException("503", null));
        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);

        job.setStatus(NotificationStatus.PENDING);
        when(sender.send(eq("b"), any(), any(), any())).thenThrow(new PushDeliveryException("503", null));
        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);
        verify(jobs).recordFailure(eq(5L), contains("503"), any());
    }

    @Test
    @DisplayName("quiet hours postpone the push until they end")
    void quietHours() {
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), eq(42L),
                eq(NotificationEventType.ALL), eq(NotificationChannel.PUSH))).thenReturn(Optional.of(
                NotificationPreference.builder().enabled(true).quietHoursStart(LocalTime.of(22, 0))
                        .quietHoursEnd(LocalTime.of(7, 0)).build()));

        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);

        verify(sender, never()).send(any(), any(), any(), any());
        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
        assertThat(job.getScheduledFor()).isEqualTo(LocalDateTime.of(2027, 1, 11, 7, 0));
    }

    @Test
    @DisplayName("a job that is no longer PENDING is skipped; a digest is sent without touching its job")
    void skippedAndDigest() {
        job.setStatus(NotificationStatus.SENT);
        consumer.consumePush(message(NotificationEventType.INQUIRY_ASSIGNED), ack);
        verify(sender, never()).send(any(), any(), any(), any());

        consumer.consumePush(message(NotificationEventType.NOTIFICATION_DIGEST), ack);
        verify(sender).send(eq("a"), any(), any(), any());
        verify(jobs, never()).save(any());
    }
}
