package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.service.ReservationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

/** The job delegates to the service, the single place for expiry side effects (issues 027 / 036). */
class ReservationExpirySchedulerTest {

    private final ReservationService service = mock(ReservationService.class);
    private final ReservationExpiryScheduler scheduler = new ReservationExpiryScheduler(service);

    @Test
    @DisplayName("expires through the service, then sends the expiry reminders")
    void delegates() {
        scheduler.expireStaleReservations();

        var order = inOrder(service);
        order.verify(service).expireReservations();
        order.verify(service).sendExpiryReminders();
    }

    @Test
    @DisplayName("a reminder failure does not break the job")
    void reminderFailureSwallowed() {
        doThrow(new IllegalStateException("x")).when(service).sendExpiryReminders();
        scheduler.expireStaleReservations();
    }
}
