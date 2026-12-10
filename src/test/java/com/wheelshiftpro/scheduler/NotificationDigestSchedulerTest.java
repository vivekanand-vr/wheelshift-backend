package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.SendResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Issue 037: digest jobs are marked SENT only after the digest was really sent. */
@DisplayName("NotificationDigestScheduler")
class NotificationDigestSchedulerTest {

    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final NotificationKafkaProducer producer = mock(NotificationKafkaProducer.class);
    private final NotificationDigestScheduler scheduler = new NotificationDigestScheduler(jobs, producer);

    private NotificationJob job(long id, int retries) {
        NotificationEvent event = NotificationEvent.builder().eventType(NotificationEventType.TASK_ASSIGNED).build();
        return NotificationJob.builder().id(id).event(event).recipientType(RecipientType.EMPLOYEE).recipientId(42L)
                .channel(NotificationChannel.IN_APP).status(NotificationStatus.SCHEDULED).retries(retries)
                .scheduledFor(LocalDateTime.now().minusMinutes(1)).build();
    }

    @Test
    @DisplayName("a successful send marks the jobs SENT")
    void sent() {
        NotificationJob a = job(1, 0);
        when(jobs.findByStatusAndScheduledForLessThanEqual(any(), any())).thenReturn(List.of(a));
        when(producer.publishJobMessage(any())).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        scheduler.processDigestBatch();

        assertThat(a.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(a.getSentAt()).isNotNull();
    }

    @Test
    @DisplayName("a failed send keeps the jobs SCHEDULED with retries/last_error; the last attempt cancels them")
    void failed() {
        NotificationJob fresh = job(1, 0);
        NotificationJob last = job(2, 3); // 4th attempt = max-attempts
        when(jobs.findByStatusAndScheduledForLessThanEqual(any(), any())).thenReturn(List.of(fresh, last));
        when(producer.publishJobMessage(any())).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));

        scheduler.processDigestBatch();

        assertThat(fresh.getStatus()).isEqualTo(NotificationStatus.SCHEDULED);
        assertThat(fresh.getRetries()).isEqualTo(1);
        assertThat(fresh.getLastError()).contains("down");
        assertThat(fresh.getSentAt()).isNull();
        assertThat(last.getStatus()).isEqualTo(NotificationStatus.CANCELLED);
    }
}
