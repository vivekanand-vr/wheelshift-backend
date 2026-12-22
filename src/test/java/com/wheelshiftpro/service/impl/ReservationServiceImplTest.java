package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.ReservationMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.SaleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReservationServiceImpl")
class ReservationServiceImplTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private CarRepository carRepository;

    @Mock
    private ClientRepository clientRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private ReservationMapper reservationMapper;

    @Mock
    private AuditService auditService;

    @Mock
    private SaleService saleService;

    @Mock
    private com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;

    @Mock
    private com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;

    @InjectMocks
    private ReservationServiceImpl reservationService;

    private Car car;
    private Client client;
    private Reservation reservation;
    private ReservationRequest request;

    @BeforeEach
    void setUp() {
        car = new Car();
        car.setId(1L);
        car.setStatus(CarStatus.AVAILABLE);
        car.setVinNumber("TEST123VIN");

        client = new Client();
        client.setId(1L);
        client.setName("John Doe");

        reservation = new Reservation();
        reservation.setId(1L);
        reservation.setCar(car);
        reservation.setClient(client);
        reservation.setStatus(ReservationStatus.CONFIRMED);
        reservation.setReservationDate(LocalDateTime.now());
        reservation.setExpiryDate(LocalDateTime.now().plusDays(7));

        request = new ReservationRequest();
        request.setCarId(1L);
        request.setClientId(1L);
        request.setExpiryDate(LocalDateTime.now().plusDays(7));
        request.setDepositAmount(new BigDecimal("1000.00"));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    @DisplayName("createReservation")
    class CreateReservation {

        @Test
        @DisplayName("should create reservation successfully")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(reservationRepository.existsByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(false);
            when(reservationMapper.toEntity(request)).thenReturn(reservation);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.save(any(Reservation.class))).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            ReservationResponse result = reservationService.createReservation(request);

            assertThat(result).isNotNull();
            verify(carRepository).save(car);
            assertThat(car.getStatus()).isEqualTo(CarStatus.RESERVED);
            verify(reservationRepository).save(any(Reservation.class));
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("CREATE"), eq(AuditLevel.REGULAR),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("should throw exception when expiry date is in the past")
        void expiryDateInPast_throws() {
            request.setExpiryDate(LocalDateTime.now().minusDays(1));

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Expiry date must be in the future");
        }

        @Test
        @DisplayName("should throw exception when deposit amount is negative")
        void depositAmountNegative_throws() {
            request.setDepositAmount(new BigDecimal("-100.00"));

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Deposit amount cannot be negative");
        }

        @Test
        @DisplayName("should throw exception when car not found")
        void carNotFound_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Car");
        }

        @Test
        @DisplayName("should throw exception when car is not available")
        void carNotAvailable_throws() {
            car.setStatus(CarStatus.SOLD);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("not available for reservation");
        }

        @Test
        @DisplayName("should throw exception when client not found")
        void clientNotFound_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Client");
        }

        @Test
        @DisplayName("should throw exception when car already has active reservation")
        void duplicateReservation_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(reservationRepository.existsByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(true);

            assertThatThrownBy(() -> reservationService.createReservation(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("already has an active reservation");
        }

        @Test
        @DisplayName("should populate relationships after mapping")
        void relationshipsPopulated() {
            setUpAuthenticatedEmployee(1L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(reservationRepository.existsByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(false);
            when(reservationMapper.toEntity(request)).thenReturn(new Reservation());
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(reservationMapper.toResponse(any())).thenReturn(new ReservationResponse());

            reservationService.createReservation(request);

            ArgumentCaptor<Reservation> captor = ArgumentCaptor.forClass(Reservation.class);
            verify(reservationRepository).save(captor.capture());
            Reservation saved = captor.getValue();
            assertThat(saved.getCar()).isEqualTo(car);
            assertThat(saved.getClient()).isEqualTo(client);
            assertThat(saved.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        }
    }

    @Nested
    @DisplayName("updateReservation")
    class UpdateReservation {

        @Test
        @DisplayName("should update reservation successfully")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            ReservationResponse result = reservationService.updateReservation(1L, request);

            assertThat(result).isNotNull();
            verify(reservationMapper).updateEntityFromRequest(request, reservation);
            verify(reservationRepository).save(reservation);
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("UPDATE"), eq(AuditLevel.REGULAR),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("a status change is refused; echoing the current status is allowed")
        void statusNotEditable() {
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            for (ReservationStatus target : List.of(ReservationStatus.CANCELLED, ReservationStatus.EXPIRED,
                    ReservationStatus.PENDING, ReservationStatus.FULFILLED)) {
                request.setStatus(target);
                assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                        .isInstanceOf(BusinessException.class)
                        .hasFieldOrPropertyWithValue("errorCode", "STATUS_NOT_EDITABLE");
            }
            verify(reservationRepository, never()).save(any());
            assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);

            setUpAuthenticatedEmployee(1L);
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            request.setStatus(ReservationStatus.CONFIRMED);
            reservationService.updateReservation(1L, request);
            verify(reservationRepository).save(reservation);
        }

        @Test
        @DisplayName("an expired reservation cannot be re-activated through the edit")
        void cannotReactivate() {
            reservation.setStatus(ReservationStatus.EXPIRED);
            request.setStatus(ReservationStatus.CONFIRMED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "STATUS_NOT_EDITABLE");
            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        }

        @Test
        @DisplayName("the deposit flag cannot be flipped through the edit")
        void depositNotEditable() {
            reservation.setDepositPaid(false);
            request.setDepositPaid(true);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "STATUS_NOT_EDITABLE");
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("a past expiry date on an active reservation is refused")
        void pastExpiry_refused() {
            request.setExpiryDate(LocalDateTime.now().minusHours(1));
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "INVALID_EXPIRY_DATE");
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("an expiry date before the reservation date is refused")
        void expiryBeforeReservationDate_refused() {
            request.setReservationDate(LocalDateTime.now().plusDays(10));
            request.setExpiryDate(LocalDateTime.now().plusDays(5));
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "INVALID_EXPIRY_DATE");
        }

        @Test
        @DisplayName("the dates of a cancelled reservation cannot be moved")
        void terminalReservation_datesLocked() {
            reservation.setStatus(ReservationStatus.CANCELLED);
            request.setExpiryDate(LocalDateTime.now().plusDays(30));
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "INVALID_RESERVATION_STATUS");
        }

        @Test
        @DisplayName("should throw exception when reservation not found")
        void reservationNotFound_throws() {
            when(reservationRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.updateReservation(1L, request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Reservation");
        }
    }

    @Nested
    @DisplayName("cancelReservation")
    class CancelReservation {

        @Test
        @DisplayName("should cancel confirmed reservation successfully")
        void confirmedReservation_cancelled() {
            car.setStatus(CarStatus.RESERVED);
            setUpAuthenticatedEmployee(1L);
            reservation.setStatus(ReservationStatus.CONFIRMED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            ReservationResponse result = reservationService.cancelReservation(1L);

            assertThat(result).isNotNull();
            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
            verify(carRepository).save(car);
            assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("STATUS_CHANGE"), eq(AuditLevel.HIGH),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("should cancel pending reservation successfully")
        void pendingReservation_cancelled() {
            car.setStatus(CarStatus.RESERVED);
            setUpAuthenticatedEmployee(1L);
            reservation.setStatus(ReservationStatus.PENDING);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            reservationService.cancelReservation(1L);

            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
            verify(carRepository).save(car);
        }

        @Test
        @DisplayName("should throw exception when trying to cancel expired reservation")
        void expiredReservation_throws() {
            reservation.setStatus(ReservationStatus.EXPIRED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.cancelReservation(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("confirmed or pending");
        }

        @Test
        @DisplayName("should throw exception when trying to cancel already cancelled reservation")
        void alreadyCancelled_throws() {
            reservation.setStatus(ReservationStatus.CANCELLED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

           assertThatThrownBy(() -> reservationService.cancelReservation(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("confirmed or pending");
        }

        @Test
        @DisplayName("a reservation fulfilled by a sale cannot be cancelled, and the sold car stays SOLD")
        void fulfilledReservation_rejected() {
            car.setStatus(CarStatus.SOLD);
            reservation.setStatus(ReservationStatus.FULFILLED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.cancelReservation(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "RESERVATION_FULFILLED");
            assertThat(car.getStatus()).isEqualTo(CarStatus.SOLD);
            verify(carRepository, never()).save(any());
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("cancelling never releases a vehicle that is no longer RESERVED (e.g. SOLD)")
        void soldVehicleNeverReleased() {
            setUpAuthenticatedEmployee(1L);
            car.setStatus(CarStatus.SOLD);
            reservation.setStatus(ReservationStatus.CONFIRMED);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            reservationService.cancelReservation(1L);

            assertThat(car.getStatus()).isEqualTo(CarStatus.SOLD);
            verify(carRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw exception when reservation not found")
        void reservationNotFound_throws() {
            when(reservationRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.cancelReservation(1L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Reservation");
        }
    }

    @Nested
    @DisplayName("updateDepositStatus")
    class UpdateDepositStatus {

        @Test
        @DisplayName("should update deposit status successfully")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(reservationMapper.toResponse(reservation)).thenReturn(new ReservationResponse());

            ReservationResponse result = reservationService.updateDepositStatus(1L, true);

            assertThat(result).isNotNull();
            assertThat(reservation.getDepositPaid()).isTrue();
            verify(reservationRepository).save(reservation);
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("UPDATE"), eq(AuditLevel.REGULAR),
                    any(Employee.class), contains("Deposit status"));
        }

        @Test
        @DisplayName("should throw exception when reservation not found")
        void reservationNotFound_throws() {
            when(reservationRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.updateDepositStatus(1L, true))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Reservation");
        }
    }

    @Nested
    @DisplayName("expireReservations")
    class ExpireReservations {

        @Test
        @DisplayName("only active reservations are expiry candidates (fulfilled ones are never expired)")
        void expiryQueryOnlyActive() throws Exception {
            String jpql = com.wheelshiftpro.repository.ReservationRepository.class
                    .getMethod("findExpiredReservations", LocalDateTime.class)
                    .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();

            assertThat(jpql).contains("r.status IN ('PENDING', 'CONFIRMED')");
            assertThat(ReservationStatus.FULFILLED.isActive()).isFalse();
            assertThat(ReservationStatus.CONFIRMED.isActive()).isTrue();
        }

        @Test
        @DisplayName("should expire past-due reservations and revert car status")
        void happyPath() {
            Car car2 = new Car();
            car2.setId(2L);
            car2.setStatus(CarStatus.RESERVED);

            Reservation reservation2 = new Reservation();
            reservation2.setId(2L);
            reservation2.setCar(car2);
            reservation2.setStatus(ReservationStatus.CONFIRMED);
            car2.setStatus(CarStatus.RESERVED);

            when(reservationRepository.findExpiredReservations(any(LocalDateTime.class)))
                    .thenReturn(List.of(reservation, reservation2));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(carRepository.save(any(Car.class))).thenReturn(car); // Both cars get saved

            reservationService.expireReservations();

            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
            assertThat(reservation2.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
            // Only car2 should be saved because car1 is not RESERVED
            verify(carRepository).save(car2);
            verify(reservationRepository, times(2)).save(any(Reservation.class));
            verify(auditService, times(2)).log(eq(AuditCategory.RESERVATION), anyLong(), eq("STATUS_CHANGE"), 
                    eq(AuditLevel.HIGH), isNull(), contains("expired"));
        }

        @Test
        @DisplayName("should not change car status when car is not reserved")
        void carNotReserved_noStatusChange() {
            car.setStatus(CarStatus.AVAILABLE);
            when(reservationRepository.findExpiredReservations(any(LocalDateTime.class)))
                    .thenReturn(List.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);

            reservationService.expireReservations();

            verify(carRepository, never()).save(car);
        }
    }

    @Nested
    @DisplayName("convertToSale")
    class ConvertToSale {

        @Test
        @DisplayName("should convert car reservation to sale successfully")
        void happyPath_car() {
            // Arrange
            car.setSellingPrice(new BigDecimal("25000.00"));
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            reservation.setVehicleType(VehicleType.CAR);
            reservation.setCar(car);
            
            SaleResponse saleResponse = new SaleResponse();
            saleResponse.setId(100L);

            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(activeEmployee()));
            when(saleService.createSale(any(SaleRequest.class))).thenReturn(saleResponse);
            when(reservationRepository.save(any(Reservation.class))).thenReturn(reservation);

            setUpAuthenticatedEmployee(50L);

            // Act
            SaleResponse result = reservationService.convertToSale(1L, 1L);

            // Assert
            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(100L);
            
            verify(saleService).createSale(argThat(request -> 
                request.getCarId().equals(1L) &&
                request.getClientId().equals(1L) &&
                request.getEmployeeId().equals(1L) &&
                request.getSalePrice().equals(new BigDecimal("25000.00"))
            ));
            verify(reservationRepository).save(reservation);
            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.FULFILLED);
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("CONVERT_TO_SALE"), 
                    eq(AuditLevel.CRITICAL), any(), anyString());
        }

        @Test
        @DisplayName("the agreed price, commission rate and payment method replace the defaults")
        void agreedTerms() {
            car.setSellingPrice(new BigDecimal("25000.00"));
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            reservation.setVehicleType(VehicleType.CAR);
            reservation.setCar(car);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(activeEmployee()));
            when(saleService.createSale(any(SaleRequest.class))).thenReturn(new SaleResponse());
            when(reservationRepository.save(any(Reservation.class))).thenReturn(reservation);
            setUpAuthenticatedEmployee(50L);

            reservationService.convertToSale(1L, 1L, new BigDecimal("24000"), new BigDecimal("3"),
                    com.wheelshiftpro.enums.PaymentMethod.CASH);

            verify(saleService).createSale(argThat(request ->
                    request.getSalePrice().compareTo(new BigDecimal("24000")) == 0
                            && request.getCommissionRate().compareTo(new BigDecimal("3")) == 0
                            && request.getPaymentMethod() == com.wheelshiftpro.enums.PaymentMethod.CASH));
        }

        @Test
        @DisplayName("should convert motorcycle reservation to sale successfully")
        void happyPath_motorcycle() {
            // Arrange
            Motorcycle motorcycle = new Motorcycle();
            motorcycle.setId(2L);
            motorcycle.setSellingPrice(new BigDecimal("15000.00"));
            motorcycle.setStatus(MotorcycleStatus.AVAILABLE);
            
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            reservation.setVehicleType(VehicleType.MOTORCYCLE);
            reservation.setCar(null);
            reservation.setMotorcycle(motorcycle);
            
            SaleResponse saleResponse = new SaleResponse();
            saleResponse.setId(101L);

            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(activeEmployee()));
            when(saleService.createSale(any(SaleRequest.class))).thenReturn(saleResponse);
            when(reservationRepository.save(any(Reservation.class))).thenReturn(reservation);

            setUpAuthenticatedEmployee(50L);

            // Act
            SaleResponse result = reservationService.convertToSale(1L, 1L);

            // Assert
            assertThat(result).isNotNull();
            assertThat(result.getId()).isEqualTo(101L);
            
            verify(saleService).createSale(argThat(request -> 
                request.getMotorcycleId().equals(2L) &&
                request.getClientId().equals(1L) &&
                request.getEmployeeId().equals(1L) &&
                request.getSalePrice().equals(new BigDecimal("15000.00"))
            ));
            verify(reservationRepository).save(reservation);
            verify(auditService).log(eq(AuditCategory.RESERVATION), eq(1L), eq("CONVERT_TO_SALE"), 
                    eq(AuditLevel.CRITICAL), any(), anyString());
        }

        @Test
        @DisplayName("should throw exception when no vehicle associated")
        void noVehicle_throws() {
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            reservation.setCar(null);
            reservation.setMotorcycle(null);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(activeEmployee()));

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("no valid vehicle");
        }

        @Test
        @DisplayName("should throw exception when reservation status is not confirmed")
        void invalidStatus_throws() {
            reservation.setStatus(ReservationStatus.PENDING);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("confirmed reservations");
        }

        @Test
        @DisplayName("should throw exception when deposit not paid")
        void depositNotPaid_throws() {
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(false);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Deposit must be paid");
        }

        @Test
        @DisplayName("should throw exception when employee not found")
        void employeeNotFound_throws() {
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Employee");
        }

        @Test
        @DisplayName("an inactive seller is refused (409 EMPLOYEE_NOT_ACTIVE) before any sale is created")
        void inactiveEmployee_throws() {
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setDepositPaid(true);
            Employee inactive = activeEmployee();
            inactive.setStatus(com.wheelshiftpro.enums.EmployeeStatus.INACTIVE);
            when(reservationRepository.findById(1L)).thenReturn(Optional.of(reservation));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(inactive));

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "EMPLOYEE_NOT_ACTIVE");
            verifyNoInteractions(saleService);
        }

        @Test
        @DisplayName("should throw exception when reservation not found")
        void reservationNotFound_throws() {
            when(reservationRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.convertToSale(1L, 1L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Reservation");
        }
    }

    @Nested
    @DisplayName("workflow notifications (issue 027)")
    class WorkflowNotifications {

        private final com.wheelshiftpro.enums.notifications.NotificationEventType CREATED =
                com.wheelshiftpro.enums.notifications.NotificationEventType.RESERVATION_CREATED;

        private void storeManagers(Long... ids) {
            java.util.List<Employee> managers = new java.util.ArrayList<>();
            for (Long id : ids) {
                Employee e = new Employee();
                e.setId(id);
                e.setStatus(com.wheelshiftpro.enums.EmployeeStatus.ACTIVE);
                managers.add(e);
            }
            when(employeeRepository.findByRoles_NameAndStatus(com.wheelshiftpro.enums.rbac.RoleType.STORE_MANAGER,
                    com.wheelshiftpro.enums.EmployeeStatus.ACTIVE)).thenReturn(managers);
        }

        @Test
        @DisplayName("create notifies the active store managers")
        void created() {
            setUpAuthenticatedEmployee(1L);
            storeManagers(20L, 21L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(reservationMapper.toEntity(request)).thenReturn(reservation);
            when(reservationRepository.save(any(Reservation.class))).thenReturn(reservation);

            reservationService.createReservation(request);

            verify(notificationEventHelper).notifyAfterCommit(eq(List.of(20L, 21L)), eq(CREATED),
                    eq("Reservation"), eq(1L), anyMap());
        }

        @Test
        @DisplayName("expiry notifies RESERVATION_EXPIRED")
        void expired() {
            storeManagers(20L);
            when(reservationRepository.findExpiredReservations(any(LocalDateTime.class))).thenReturn(List.of(reservation));

            reservationService.expireReservations();

            verify(notificationEventHelper).notifyAfterCommit(eq(List.of(20L)),
                    eq(com.wheelshiftpro.enums.notifications.NotificationEventType.RESERVATION_EXPIRED),
                    eq("Reservation"), eq(1L), anyMap());
        }

        @Test
        @DisplayName("expiry reminder goes out once: the reservation is marked")
        void expiringReminder() {
            storeManagers(20L);
            reservation.setExpiryDate(LocalDateTime.now().plusHours(5));
            when(reservationRepository.findDueForExpiryReminder(any(), any())).thenReturn(List.of(reservation));

            reservationService.sendExpiryReminders();

            assertThat(reservation.getExpiryReminderSentAt()).isNotNull();
            verify(reservationRepository).save(reservation);
            verify(notificationEventHelper).notifyAfterCommit(eq(List.of(20L)),
                    eq(com.wheelshiftpro.enums.notifications.NotificationEventType.RESERVATION_EXPIRING),
                    eq("Reservation"), eq(1L), anyMap());
        }
    }

    private static Employee activeEmployee() {
        Employee e = new Employee();
        e.setId(1L);
        e.setStatus(com.wheelshiftpro.enums.EmployeeStatus.ACTIVE);
        return e;
    }

    private void setUpAuthenticatedEmployee(Long employeeId) {
        Employee e = new Employee();
        e.setId(employeeId);
        EmployeeUserDetails principal = mock(EmployeeUserDetails.class);
        when(principal.getId()).thenReturn(employeeId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Collections.emptyList()));
        when(employeeRepository.getReferenceById(employeeId)).thenReturn(e);
    }
}
