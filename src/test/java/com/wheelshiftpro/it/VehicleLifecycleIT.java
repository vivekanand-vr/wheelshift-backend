package com.wheelshiftpro.it;

import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.service.CarService;
import com.wheelshiftpro.service.ReservationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Vehicle rules that depend on the real schema: nullable vehicle columns and foreign keys. */
@DisplayName("Vehicles on MySQL")
class VehicleLifecycleIT extends IntegrationTestBase {

    @Autowired
    CarService carService;

    @Autowired
    ReservationService reservationService;

    @Test
    @DisplayName("a motorcycle can be reserved (reservations.car_id is nullable)")
    void reserveMotorcycle() {
        record Fixture(Motorcycle motorcycle, Client client) {}
        Fixture f = committed(() -> new Fixture(motorcycle(location(10, 0, 1), MotorcycleStatus.AVAILABLE, "5000"),
                client()));
        ReservationRequest request = new ReservationRequest();
        request.setMotorcycleId(f.motorcycle().getId());
        request.setClientId(f.client().getId());
        request.setReservationDate(LocalDateTime.now());
        request.setExpiryDate(LocalDateTime.now().plusDays(7));
        request.setDepositAmount(new BigDecimal("500"));

        ReservationResponse reservation = reservationService.createReservation(request);

        assertThat(reservation.getMotorcycleId()).isEqualTo(f.motorcycle().getId());
        assertThat(jdbc.queryForObject("SELECT status FROM motorcycles WHERE id = ?", String.class,
                f.motorcycle().getId())).isEqualTo("RESERVED");
    }

    @Test
    @DisplayName("a car that was moved can be deleted; its movement history goes with it")
    void deleteMovedCar() {
        record Fixture(Car car, StorageLocation target) {}
        Fixture f = committed(() -> new Fixture(car(location(10, 1, 0), CarStatus.AVAILABLE, "8000"), location(10, 0, 0)));
        Long id = f.car().getId();
        carService.moveCarToLocation(id, f.target().getId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM car_movements WHERE car_id = ?", Long.class, id)).isEqualTo(1);

        carService.deleteCar(id);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cars WHERE id = ?", Long.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM car_movements WHERE car_id = ?", Long.class, id)).isZero();
    }
}
