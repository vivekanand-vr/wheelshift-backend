package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.impl.ReservationServiceImpl;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Issue 036: running the scheduled job (not just the service method) expires overdue reservations and releases
 * the reserved car and motorcycle, with an audit entry; a vehicle sold meanwhile is left alone.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ReservationExpiryScheduler releases vehicles")
class ReservationExpiryReleaseTest {

    @Mock ReservationRepository reservationRepository;
    @Mock CarRepository carRepository;
    @Mock MotorcycleRepository motorcycleRepository;
    @Mock EmployeeRepository employeeRepository;
    @Mock AuditService auditService;
    @Mock NotificationEventHelper notificationEventHelper;
    @InjectMocks ReservationServiceImpl reservationService;

    private Reservation reservation(long id, Car car, Motorcycle motorcycle) {
        Reservation r = new Reservation();
        r.setId(id);
        r.setCar(car);
        r.setMotorcycle(motorcycle);
        r.setVehicleType(motorcycle != null ? VehicleType.MOTORCYCLE : VehicleType.CAR);
        r.setStatus(ReservationStatus.CONFIRMED);
        r.setClient(new Client());
        r.setExpiryDate(LocalDateTime.now().minusMinutes(1));
        return r;
    }

    @Test
    @DisplayName("the job frees a reserved car and a reserved motorcycle and audits each expiry")
    void jobReleasesVehicles() {
        Car car = new Car();
        car.setId(1L);
        car.setStatus(CarStatus.RESERVED);
        Motorcycle moto = new Motorcycle();
        moto.setId(2L);
        moto.setStatus(MotorcycleStatus.RESERVED);
        Car sold = new Car();
        sold.setId(3L);
        sold.setStatus(CarStatus.SOLD);
        Reservation carReservation = reservation(10L, car, null);
        Reservation motoReservation = reservation(11L, null, moto);
        Reservation soldReservation = reservation(12L, sold, null);
        when(reservationRepository.findExpiredReservations(any()))
                .thenReturn(List.of(carReservation, motoReservation, soldReservation));
        when(reservationRepository.findDueForExpiryReminder(any(), any())).thenReturn(List.of());

        new ReservationExpiryScheduler(reservationService).expireStaleReservations();

        assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);
        assertThat(moto.getStatus()).isEqualTo(MotorcycleStatus.AVAILABLE);
        assertThat(sold.getStatus()).isEqualTo(CarStatus.SOLD);
        assertThat(List.of(carReservation, motoReservation, soldReservation))
                .extracting(Reservation::getStatus).containsOnly(ReservationStatus.EXPIRED);
        verify(auditService).log(eq(AuditCategory.RESERVATION), eq(10L), eq("STATUS_CHANGE"), eq(AuditLevel.HIGH),
                isNull(), anyString());
        verify(auditService).log(eq(AuditCategory.RESERVATION), eq(11L), eq("STATUS_CHANGE"), eq(AuditLevel.HIGH),
                isNull(), anyString());
    }
}
