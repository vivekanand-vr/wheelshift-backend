package com.wheelshiftpro.messaging;

import com.wheelshiftpro.entity.notifications.NotificationEvent;
import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import com.wheelshiftpro.repository.notifications.NotificationTemplateRepository;
import com.wheelshiftpro.service.notifications.NotificationTemplateService;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.HashMap;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issue 037: a failed Kafka send is recorded on the job (FAILED, retries, last_error), not only logged. */
@DisplayName("NotificationKafkaProducer")
class NotificationKafkaProducerTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, NotificationJobMessage> kafka = mock(KafkaTemplate.class);
    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final NotificationKafkaProducer producer = new NotificationKafkaProducer(kafka,
            mock(NotificationTemplateRepository.class), mock(NotificationTemplateService.class), jobs);

    private NotificationJob job() {
        NotificationEvent event = NotificationEvent.builder().id(1L).eventType(NotificationEventType.TASK_ASSIGNED)
                .payload(new HashMap<>()).build();
        return NotificationJob.builder().id(7L).event(event).recipientType(RecipientType.EMPLOYEE).recipientId(42L)
                .channel(NotificationChannel.IN_APP).build();
    }

    @Test
    @DisplayName("an asynchronous send failure marks the job FAILED")
    void asyncFailure() {
        when(kafka.send(anyString(), anyString(), any())).thenReturn(
                CompletableFuture.failedFuture(new TimeoutException("broker down")));

        producer.send(job());

        verify(jobs).recordFailure(eq(7L), contains("broker down"), any());
    }

    @Test
    @DisplayName("a synchronous send failure (e.g. metadata timeout) marks the job FAILED")
    void syncFailure() {
        when(kafka.send(anyString(), anyString(), any())).thenThrow(new org.apache.kafka.common.KafkaException("no metadata"));

        producer.send(job());

        verify(jobs).recordFailure(eq(7L), contains("no metadata"), any());
    }

    @Test
    @DisplayName("a successful send records nothing")
    void success() {
        when(kafka.send(anyString(), anyString(), any())).thenReturn(new CompletableFuture<>());

        producer.send(job());

        verify(jobs, never()).recordFailure(any(), any(), any());
    }
}
