package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issues 037 / 039: FAILED → retried with back-off → CANCELLED; stuck PENDING jobs are re-sent. */
@DisplayName("NotificationRepublishScheduler")
class NotificationRepublishSchedulerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 12, 0);

    private final NotificationJobRepository jobs = mock(NotificationJobRepository.class);
    private final NotificationKafkaProducer producer = mock(NotificationKafkaProducer.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();
    private NotificationRepublishScheduler scheduler;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        @SuppressWarnings("unchecked")
        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        org.mockito.Mockito.doAnswer(inv -> {
            ((java.util.function.Consumer<MeterRegistry>) inv.getArgument(0)).accept(registry);
            return null;
        }).when(provider).ifAvailable(any());
        scheduler = new NotificationRepublishScheduler(jobs, producer, tm, provider, 5, 60, 300);
        scheduler.setClock(Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        when(jobs.findExhaustedFailures(anyInt(), any())).thenReturn(List.of());
        when(jobs.findRetryableFailures(anyInt(), any())).thenReturn(List.of());
        when(jobs.findStuckPending(any(), any(), any())).thenReturn(List.of());
    }

    private static NotificationJob job(NotificationStatus status, int retries, LocalDateTime updated) {
        return NotificationJob.builder().id(1L).status(status).retries(retries)
                .createdAt(updated).updatedAt(updated).build();
    }

    @Test
    @DisplayName("a FAILED job past its back-off goes back to PENDING and is sent again")
    void retryAfterBackoff() {
        NotificationJob failed = job(NotificationStatus.FAILED, 1, NOW.minusMinutes(2)); // back-off 60 s
        when(jobs.findRetryableFailures(anyInt(), any())).thenReturn(List.of(failed));

        scheduler.republish();

        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.PENDING);
        assertThat(failed.getLastAttemptAt()).isEqualTo(NOW);
        verify(producer).send(failed);
    }

    @Test
    @DisplayName("a FAILED job still within its back-off waits")
    void waitsForBackoff() {
        NotificationJob failed = job(NotificationStatus.FAILED, 3, NOW.minusMinutes(2)); // back-off 4 min
        when(jobs.findRetryableFailures(anyInt(), any())).thenReturn(List.of(failed));

        scheduler.republish();

        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
        verify(producer, never()).send(any());
    }

    @Test
    @DisplayName("a FAILED job out of attempts is CANCELLED")
    void cancelled() {
        NotificationJob exhausted = job(NotificationStatus.FAILED, 5, NOW.minusHours(2));
        when(jobs.findExhaustedFailures(anyInt(), any())).thenReturn(List.of(exhausted));

        scheduler.republish();

        assertThat(exhausted.getStatus()).isEqualTo(NotificationStatus.CANCELLED);
        verify(producer, never()).send(any());
    }

    @Test
    @DisplayName("a PENDING job whose send was lost is re-sent and counted; the last attempt cancels it")
    void stuckPending() {
        NotificationJob lost = job(NotificationStatus.PENDING, 0, NOW.minusMinutes(10));
        NotificationJob hopeless = job(NotificationStatus.PENDING, 4, NOW.minusHours(3));
        hopeless.setId(2L);
        when(jobs.findStuckPending(any(), any(), any())).thenReturn(List.of(lost, hopeless));

        scheduler.republish();

        assertThat(lost.getRetries()).isEqualTo(1);
        assertThat(lost.getLastAttemptAt()).isEqualTo(NOW);
        verify(producer).send(lost);
        assertThat(hopeless.getStatus()).isEqualTo(NotificationStatus.CANCELLED);
        assertThat(hopeless.getLastError()).contains("5 attempts");
    }

    @Test
    @DisplayName("back-off doubles from the base and is capped at one hour; the stuck gauge is published")
    void backoffAndGauge() {
        assertThat(scheduler.backoff(1)).isEqualTo(Duration.ofSeconds(60));
        assertThat(scheduler.backoff(3)).isEqualTo(Duration.ofSeconds(240));
        assertThat(scheduler.backoff(10)).isEqualTo(Duration.ofHours(1));

        when(jobs.countPendingCreatedBefore(any())).thenReturn(3L);
        scheduler.republish();
        assertThat(registry.get("wheelshift.notifications.pending.stuck").gauge().value()).isEqualTo(3.0);
    }
}
