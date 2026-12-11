package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.notifications.NotificationJob;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.messaging.NotificationKafkaProducer;
import com.wheelshiftpro.repository.notifications.NotificationJobRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Makes notification delivery at-least-once (issues 037 / 039). Every run (1 minute by default):
 * <ol>
 *   <li>FAILED jobs that used up {@code notification.delivery.max-attempts} → CANCELLED;</li>
 *   <li>FAILED jobs whose back-off has passed → PENDING and sent again;</li>
 *   <li>PENDING jobs not delivered within {@code notification.delivery.stuck-after-seconds} of their last hand-off
 *       (send lost: Kafka down, executor full, process killed with sends queued) → sent again, counted as an
 *       attempt, CANCELLED after the maximum.</li>
 * </ol>
 * Back-off doubles per attempt from {@code notification.delivery.backoff-seconds}, capped at one hour. Re-sends
 * can duplicate a message in Kafka; the consumers deliver a job only while it is PENDING, so the user sees it once.
 * The gauge {@code wheelshift.notifications.pending.stuck} counts PENDING jobs older than one minute (alert on it).
 * ShedLock-guarded: one node runs it.
 */
@Component
@Slf4j
public class NotificationRepublishScheduler {

    private static final int BATCH = 200;
    private static final Duration MAX_BACKOFF = Duration.ofHours(1);

    private final NotificationJobRepository jobRepository;
    private final NotificationKafkaProducer producer;
    private final TransactionTemplate transaction;
    private final int maxAttempts;
    private final long backoffSeconds;
    private final long stuckAfterSeconds;
    private final AtomicLong stuckPending = new AtomicLong();
    private Clock clock = Clock.systemDefaultZone();

    public NotificationRepublishScheduler(NotificationJobRepository jobRepository,
                                          NotificationKafkaProducer producer,
                                          PlatformTransactionManager transactionManager,
                                          ObjectProvider<MeterRegistry> meterRegistry,
                                          @Value("${notification.delivery.max-attempts:4}") int maxAttempts,
                                          @Value("${notification.delivery.backoff-seconds:60}") long backoffSeconds,
                                          @Value("${notification.delivery.stuck-after-seconds:300}") long stuckAfterSeconds) {
        this.jobRepository = jobRepository;
        this.producer = producer;
        this.transaction = new TransactionTemplate(transactionManager);
        this.maxAttempts = maxAttempts;
        this.backoffSeconds = backoffSeconds;
        this.stuckAfterSeconds = stuckAfterSeconds;
        meterRegistry.ifAvailable(registry -> Gauge.builder("wheelshift.notifications.pending.stuck", stuckPending, AtomicLong::get)
                .description("PENDING notification jobs created more than a minute ago")
                .register(registry));
    }

    /** For tests. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${notification.delivery.republish-interval-ms:60000}")
    @SchedulerLock(name = "NotificationRepublishScheduler", lockAtMostFor = "5m", lockAtLeastFor = "20s")
    public void republish() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<NotificationJob> toSend = new ArrayList<>();

        transaction.executeWithoutResult(status -> {
            // 1. Out of attempts
            for (NotificationJob job : jobRepository.findExhaustedFailures(maxAttempts, PageRequest.of(0, BATCH))) {
                cancel(job, now);
            }

            // 2. Failed, back-off over: try again
            for (NotificationJob job : jobRepository.findRetryableFailures(maxAttempts, PageRequest.of(0, BATCH))) {
                LocalDateTime failedAt = job.getUpdatedAt() != null ? job.getUpdatedAt() : job.getCreatedAt();
                if (!failedAt.plus(backoff(retries(job))).isAfter(now)) {
                    job.setStatus(NotificationStatus.PENDING);
                    job.setLastAttemptAt(now);
                    job.setUpdatedAt(now);
                    jobRepository.save(job);
                    toSend.add(job);
                }
            }

            // 3. Pending but never delivered
            LocalDateTime stuckBefore = now.minusSeconds(stuckAfterSeconds);
            for (NotificationJob job : jobRepository.findStuckPending(stuckBefore, now, PageRequest.of(0, BATCH))) {
                LocalDateTime lastHandOff = job.getLastAttemptAt() != null ? job.getLastAttemptAt() : job.getCreatedAt();
                if (lastHandOff.plus(backoff(retries(job))).isAfter(now)) {
                    continue;
                }
                int attempts = retries(job) + 1;
                job.setRetries(attempts);
                if (attempts >= maxAttempts) {
                    job.setLastError("Not delivered after " + attempts + " attempts");
                    cancel(job, now);
                    continue;
                }
                job.setLastAttemptAt(now);
                job.setUpdatedAt(now);
                jobRepository.save(job);
                toSend.add(job);
            }
        });

        // Send after the state is committed (the consumer must see PENDING)
        for (NotificationJob job : toSend) {
            producer.send(job);
        }
        if (!toSend.isEmpty()) {
            log.info("Re-published {} notification job(s)", toSend.size());
        }

        stuckPending.set(jobRepository.countPendingCreatedBefore(now.minusMinutes(1)));
    }

    private void cancel(NotificationJob job, LocalDateTime now) {
        job.setStatus(NotificationStatus.CANCELLED);
        job.setUpdatedAt(now);
        jobRepository.save(job);
        log.warn("Notification job {} cancelled after {} attempt(s): {}", job.getId(), retries(job), job.getLastError());
    }

    private static int retries(NotificationJob job) {
        return job.getRetries() != null ? job.getRetries() : 0;
    }

    /** {@code backoff-seconds × 2^(attempts − 1)}, capped at one hour (no wait before the first retry's base). */
    Duration backoff(int attempts) {
        if (attempts <= 0) {
            return Duration.ZERO;
        }
        long seconds = backoffSeconds * (1L << Math.min(attempts - 1, 20));
        Duration d = Duration.ofSeconds(seconds);
        return d.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : d;
    }
}
