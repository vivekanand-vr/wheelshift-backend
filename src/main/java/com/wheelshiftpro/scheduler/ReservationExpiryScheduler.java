package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.service.ReservationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


/**
 * Scheduled job for reservation expiry. Every run (5 minutes by default):
 * <ol>
 *   <li>expires overdue PENDING/CONFIRMED reservations through {@link ReservationService#expireReservations()},
 *       the single place for their side effects (vehicle back to AVAILABLE, audit, {@code RESERVATION_EXPIRED});</li>
 *   <li>sends the once-per-reservation {@code RESERVATION_EXPIRING} reminder 24 h before expiry.</li>
 * </ol>
 * Each step runs in the service's own read-write transaction. Protected by ShedLock so that only one node
 * executes the job at a time in a clustered deployment.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ReservationExpiryScheduler {

    private final ReservationService reservationService;

    @Scheduled(fixedDelayString = "${reservation.expiry.check-interval-ms:300000}")
    @SchedulerLock(name = "ReservationExpiryScheduler", lockAtMostFor = "4m", lockAtLeastFor = "1m")
    public void expireStaleReservations() {
        reservationService.expireReservations();
        try {
            reservationService.sendExpiryReminders();
        } catch (RuntimeException e) {
            log.error("Reservation expiry reminders failed: {}", e.getMessage(), e);
        }
    }
}
