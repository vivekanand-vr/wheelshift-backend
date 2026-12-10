package com.wheelshiftpro.it;

import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.scheduler.ReservationExpiryScheduler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A scheduled job's writes are committed on MySQL (issue 009: they ran in read-only transactions, which MySQL
 * refuses or silently drops) and an expired reservation releases its vehicle (issue 036). The reservation's
 * generated "active vehicle" key (issue 018) is freed by the expiry.
 */
@DisplayName("Scheduler writes on MySQL")
class SchedulerWritesIT extends IntegrationTestBase {

    @Autowired
    ReservationExpiryScheduler expiryScheduler;

    private Reservation reservation(Car car, Client client, ReservationStatus status, LocalDateTime expiry) {
        return persist(Reservation.builder().car(car).vehicleType(VehicleType.CAR).client(client)
                .reservationDate(LocalDateTime.now().minusDays(3)).expiryDate(expiry).status(status).build());
    }

    @Test
    @DisplayName("expiry job: reservation EXPIRED and car AVAILABLE again, committed; the car can be reserved again")
    void expiryReleasesVehicle() {
        record Fixture(Car car, Client client, Reservation reservation) {}
        Fixture f = committed(() -> {
            Car car = car(location(10, 1, 0), CarStatus.RESERVED, "8000");
            Client client = client();
            return new Fixture(car, client,
                    reservation(car, client, ReservationStatus.CONFIRMED, LocalDateTime.now().minusDays(1)));
        });

        // one call per JVM: the ShedLock lock is held for at least a minute after a run
        expiryScheduler.expireStaleReservations();

        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class,
                f.reservation().getId())).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM cars WHERE id = ?", String.class, f.car().getId()))
                .isEqualTo("AVAILABLE");

        // the expired reservation no longer holds the vehicle's active key, so a new one fits — but only one
        committed(() -> reservation(em.find(Car.class, f.car().getId()), em.find(Client.class, f.client().getId()),
                ReservationStatus.CONFIRMED, LocalDateTime.now().plusDays(2)));
        assertThatThrownBy(() -> committed(() -> reservation(em.find(Car.class, f.car().getId()),
                em.find(Client.class, f.client().getId()), ReservationStatus.PENDING, LocalDateTime.now().plusDays(2))))
                // persisted through the raw EntityManager, so Hibernate's exception is not translated by Spring
                .hasStackTraceContaining("uk_reservation_active_vehicle");
    }
}
