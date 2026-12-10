package com.wheelshiftpro.service.impl.notifications;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.JacksonConfig;
import com.wheelshiftpro.dto.response.dashboard.AdminDashboardResponse;
import com.wheelshiftpro.dto.response.notifications.NotificationJobResponse;
import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.messaging.NotificationJobMessage;
import com.wheelshiftpro.messaging.NotificationKafkaConsumer;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationPreferenceRepository;
import com.wheelshiftpro.service.impl.DashboardServiceImpl;
import com.wheelshiftpro.service.notifications.NotificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Read state is separate from delivery state (issue 008): delivering a notification does not mark it read, and
 * the dashboard widget reads IN_APP notifications and maps "read" from {@code readAt}.
 */
class NotificationReadStateTest {

    @Test
    @DisplayName("the Kafka consumer marks a job SENT on delivery but leaves it unread")
    void deliveryDoesNotMarkRead() {
        NotificationJobRepository jobs = mock(NotificationJobRepository.class);
        NotificationPreferenceRepository preferences = mock(NotificationPreferenceRepository.class);
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        NotificationKafkaConsumer consumer =
                new NotificationKafkaConsumer(mock(StringRedisTemplate.class), mapper, jobs, preferences, "UTC");

        NotificationEvent event = NotificationEvent.builder().eventType(NotificationEventType.TASK_ASSIGNED).build();
        NotificationJob job = NotificationJob.builder().id(5L).event(event).recipientType(RecipientType.EMPLOYEE)
                .recipientId(42L).channel(NotificationChannel.IN_APP).status(NotificationStatus.PENDING).build();
        when(jobs.findById(5L)).thenReturn(Optional.of(job));
        when(preferences.findByPrincipalTypeAndPrincipalIdAndEventTypeAndChannel(any(), any(), any(), any()))
                .thenReturn(Optional.empty());

        consumer.consumeInApp(NotificationJobMessage.builder().jobId(5L).recipientType(RecipientType.EMPLOYEE)
                .recipientId(42L).channel(NotificationChannel.IN_APP).build(), 0, 0L, mock(Acknowledgment.class));

        assertThat(job.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(job.getSentAt()).isNotNull();
        assertThat(job.getReadAt()).isNull();
    }

    @Test
    @DisplayName("dashboard widget: IN_APP channel (not null), unread count and isRead from readAt")
    void dashboardWidget() {
        NotificationService notificationService = mock(NotificationService.class);
        // repositories are not used by the widget; notificationService is the 10th constructor argument
        DashboardServiceImpl dashboard = new DashboardServiceImpl(
                null, null, null, null, null, null, null, null, null, notificationService, null, null, null, null, null, null);
        when(notificationService.getUnreadCount(RecipientType.EMPLOYEE, 42L, NotificationChannel.IN_APP)).thenReturn(1L);
        NotificationJobResponse unread = NotificationJobResponse.builder().id(1L).sentAt(LocalDateTime.now())
                .createdAt(LocalDateTime.now()).build();
        NotificationJobResponse read = NotificationJobResponse.builder().id(2L).sentAt(LocalDateTime.now())
                .readAt(LocalDateTime.now()).createdAt(LocalDateTime.now()).build();
        when(notificationService.getNotificationsForRecipient(eq(RecipientType.EMPLOYEE), eq(42L),
                eq(NotificationChannel.IN_APP), any())).thenReturn(new PageImpl<>(List.of(unread, read)));

        AdminDashboardResponse.NotificationsWidget widget =
                ReflectionTestUtils.invokeMethod(dashboard, "buildNotificationsWidget", 42L);

        assertThat(widget).isNotNull();
        assertThat(widget.getUnreadCount()).isEqualTo(1L);
        assertThat(widget.getRecent()).extracting(AdminDashboardResponse.NotificationItem::getIsRead)
                .containsExactly(false, true);
        verify(notificationService).getUnreadCount(RecipientType.EMPLOYEE, 42L, NotificationChannel.IN_APP);
    }
}
