package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.ReservationMapper;
import com.wheelshiftpro.mapper.SaleMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.ReservationRepository;
import com.wheelshiftpro.repository.SaleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.ClientService;
import com.wheelshiftpro.service.SaleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Motorcycle reservations and sales previously failed because both services only resolved carId.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Motorcycle reservations & sales")
class MotorcycleReservationAndSaleTest {

    private static Motorcycle motorcycle(MotorcycleStatus status) {
        Motorcycle m = new Motorcycle();
        m.setId(7L);
        m.setStatus(status);
        m.setVinNumber("MOTOVIN0000000007");
        return m;
    }

    private static Client client() {
        Client c = new Client();
        c.setId(1L);
        c.setName("John Doe");
        return c;
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("reservations")
    class Reservations {

        @Mock ReservationRepository reservationRepository;
        @Mock CarRepository carRepository;
        @Mock MotorcycleRepository motorcycleRepository;
        @Mock ClientRepository clientRepository;
        @Mock EmployeeRepository employeeRepository;
        @Mock ReservationMapper reservationMapper;
        @Mock AuditService auditService;
        @Mock SaleService saleService;

        @Mock com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;
        @Mock com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;
        @InjectMocks ReservationServiceImpl service;

        private ReservationRequest request() {
            ReservationRequest r = new ReservationRequest();
            r.setMotorcycleId(7L);
            r.setClientId(1L);
            r.setExpiryDate(LocalDateTime.now().plusDays(7));
            r.setDepositAmount(new BigDecimal("500"));
            return r;
        }

        @Test
        @DisplayName("create: reserves an AVAILABLE motorcycle and records the vehicle type")
        void createReservesMotorcycle() {
            Motorcycle moto = motorcycle(MotorcycleStatus.AVAILABLE);
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.of(moto));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client()));
            when(reservationRepository.existsByMotorcycleIdAndStatusIn(eqL(7L), anyCollection())).thenReturn(false);
            when(reservationMapper.toEntity(any())).thenReturn(new Reservation());
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));
            when(reservationMapper.toResponse(any())).thenReturn(new ReservationResponse());

            service.createReservation(request());

            ArgumentCaptor<Reservation> saved = ArgumentCaptor.forClass(Reservation.class);
            verify(reservationRepository).save(saved.capture());
            assertThat(saved.getValue().getMotorcycle()).isSameAs(moto);
            assertThat(saved.getValue().getCar()).isNull();
            assertThat(saved.getValue().getVehicleType()).isEqualTo(VehicleType.MOTORCYCLE);
            assertThat(saved.getValue().getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
            assertThat(moto.getStatus()).isEqualTo(MotorcycleStatus.RESERVED);
            verify(motorcycleRepository).save(moto);
            verify(carRepository, never()).findById(any());
        }

        @Test
        @DisplayName("create: motorcycle not AVAILABLE → MOTORCYCLE_NOT_AVAILABLE")
        void createRejectsUnavailable() {
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.of(motorcycle(MotorcycleStatus.MAINTENANCE)));

            assertThatThrownBy(() -> service.createReservation(request()))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "MOTORCYCLE_NOT_AVAILABLE");
        }

        @Test
        @DisplayName("create: motorcycle with an active reservation → RESERVATION_EXISTS")
        void createRejectsDuplicateActive() {
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.of(motorcycle(MotorcycleStatus.AVAILABLE)));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client()));
            when(reservationRepository.existsByMotorcycleIdAndStatusIn(eqL(7L), anyCollection())).thenReturn(true);

            assertThatThrownBy(() -> service.createReservation(request()))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "RESERVATION_EXISTS");
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("create: unknown motorcycle → 404")
        void createUnknownMotorcycle() {
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createReservation(request()))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("create: both carId and motorcycleId, or neither → rejected")
        void createRequiresExactlyOneVehicle() {
            ReservationRequest both = request();
            both.setCarId(1L);
            assertThatThrownBy(() -> service.createReservation(both))
                    .hasFieldOrPropertyWithValue("errorCode", "SINGLE_VEHICLE_REQUIRED");

            ReservationRequest neither = request();
            neither.setMotorcycleId(null);
            assertThatThrownBy(() -> service.createReservation(neither))
                    .hasFieldOrPropertyWithValue("errorCode", "VEHICLE_REQUIRED");
        }

        @Test
        @DisplayName("cancel: releases the motorcycle back to AVAILABLE (previously NPE on getCar())")
        void cancelReleasesMotorcycle() {
            Motorcycle moto = motorcycle(MotorcycleStatus.RESERVED);
            Reservation r = new Reservation();
            r.setId(3L);
            r.setMotorcycle(moto);
            r.setStatus(ReservationStatus.CONFIRMED);
            when(reservationRepository.findById(3L)).thenReturn(Optional.of(r));
            when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0));
            when(reservationMapper.toResponse(any())).thenReturn(new ReservationResponse());

            service.cancelReservation(3L);

            assertThat(r.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
            assertThat(moto.getStatus()).isEqualTo(MotorcycleStatus.AVAILABLE);
            verify(motorcycleRepository).save(moto);
        }

        @Test
        @DisplayName("expiry job: releases a still-RESERVED motorcycle, leaves a sold one alone")
        void expiryReleasesOnlyReserved() {
            Motorcycle reserved = motorcycle(MotorcycleStatus.RESERVED);
            Motorcycle sold = motorcycle(MotorcycleStatus.SOLD);
            sold.setId(8L);
            Reservation r1 = new Reservation();
            r1.setId(1L);
            r1.setMotorcycle(reserved);
            Reservation r2 = new Reservation();
            r2.setId(2L);
            r2.setMotorcycle(sold);
            when(reservationRepository.findExpiredReservations(any())).thenReturn(List.of(r1, r2));

            service.expireReservations();

            assertThat(reserved.getStatus()).isEqualTo(MotorcycleStatus.AVAILABLE);
            assertThat(sold.getStatus()).isEqualTo(MotorcycleStatus.SOLD);
            assertThat(r1.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
            verify(motorcycleRepository).save(reserved);
            verify(motorcycleRepository, never()).save(sold);
        }

        private Long eqL(long v) {
            return org.mockito.ArgumentMatchers.eq(v);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("sales")
    class Sales {

        @Mock SaleRepository saleRepository;
        @Mock CarRepository carRepository;
        @Mock MotorcycleRepository motorcycleRepository;
        @Mock ClientRepository clientRepository;
        @Mock EmployeeRepository employeeRepository;
        @Mock ReservationRepository reservationRepository;
        @Mock StorageLocationRepository storageLocationRepository;
        @Mock FinancialTransactionRepository financialTransactionRepository;
        @Mock SaleMapper saleMapper;
        @Mock ClientService clientService;
        @Mock AuditService auditService;
        @Mock com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;
        @Mock com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;
        @InjectMocks SaleServiceImpl service;

        private SaleRequest request() {
            return SaleRequest.builder()
                    .motorcycleId(7L)
                    .clientId(1L)
                    .employeeId(2L)
                    .saleDate(LocalDateTime.now().minusMinutes(1))
                    .salePrice(new BigDecimal("8000"))
                    .commissionRate(new BigDecimal("5"))
                    .build();
        }

        private void stubCommon(Motorcycle moto) {
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.of(moto));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client()));
            when(employeeRepository.findById(2L)).thenReturn(Optional.of(new Employee()));
        }

        @Test
        @DisplayName("create: marks the motorcycle SOLD, records vehicle type and a motorcycle ledger entry")
        void createSellsMotorcycle() {
            Motorcycle moto = motorcycle(MotorcycleStatus.AVAILABLE);
            com.wheelshiftpro.entity.StorageLocation yard = new com.wheelshiftpro.entity.StorageLocation();
            yard.setId(4L);
            yard.setTotalCapacity(10);
            yard.setCurrentMotorcycleCount(3);
            moto.setStorageLocation(yard);
            stubCommon(moto);
            Sale entity = new Sale();
            entity.setSalePrice(new BigDecimal("8000"));
            entity.setCommissionRate(new BigDecimal("5"));
            when(saleMapper.toEntity(any())).thenReturn(entity);
            when(saleRepository.save(any(Sale.class))).thenAnswer(inv -> inv.getArgument(0));
            Reservation active = new Reservation();
            when(reservationRepository.findByMotorcycleIdAndStatusIn(eqL(7L), anyCollection()))
                    .thenReturn(List.of(active));
            when(saleMapper.toResponse(any())).thenReturn(new SaleResponse());

            service.createSale(request());

            assertThat(moto.getStatus()).isEqualTo(MotorcycleStatus.SOLD);
            verify(motorcycleRepository).save(moto);
            assertThat(entity.getMotorcycle()).isSameAs(moto);
            assertThat(entity.getCar()).isNull();
            assertThat(entity.getVehicleType()).isEqualTo(VehicleType.MOTORCYCLE);
            assertThat(active.getStatus()).isEqualTo(ReservationStatus.FULFILLED);
            // the sold motorcycle frees its slot (the V19 triggers this used to rely on were dropped in V20)
            assertThat(yard.getCurrentMotorcycleCount()).isEqualTo(2);
            verify(storageLocationRepository).releaseMotorcycleSlot(any());
            verify(clientService).incrementPurchaseCount(org.mockito.ArgumentMatchers.eq(1L), any(java.time.LocalDate.class));

            ArgumentCaptor<FinancialTransaction> tx = ArgumentCaptor.forClass(FinancialTransaction.class);
            verify(financialTransactionRepository).save(tx.capture());
            assertThat(tx.getValue().getMotorcycle()).isSameAs(moto);
            assertThat(tx.getValue().getCar()).isNull();
            assertThat(tx.getValue().getVehicleType()).isEqualTo(VehicleType.MOTORCYCLE);
            assertThat(tx.getValue().getTransactionType()).isEqualTo(TransactionType.SALE);
            assertThat(tx.getValue().getDescription()).contains("motorcycle").contains("MOTOVIN0000000007");
        }

        @Test
        @DisplayName("create: already sold → MOTORCYCLE_ALREADY_SOLD")
        void createRejectsSold() {
            when(motorcycleRepository.findById(7L)).thenReturn(Optional.of(motorcycle(MotorcycleStatus.SOLD)));

            assertThatThrownBy(() -> service.createSale(request()))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "MOTORCYCLE_ALREADY_SOLD");
        }

        @Test
        @DisplayName("update: motorcycle sale can be edited; changing the motorcycle is rejected")
        void updateImmutableMotorcycle() {
            Motorcycle moto = motorcycle(MotorcycleStatus.SOLD);
            Sale sale = new Sale();
            sale.setMotorcycle(moto);
            sale.setSalePrice(new BigDecimal("8000"));
            when(saleRepository.findById(5L)).thenReturn(Optional.of(sale));

            SaleRequest other = request();
            other.setMotorcycleId(99L);

            assertThatThrownBy(() -> service.updateSale(5L, other))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "IMMUTABLE_VEHICLE");
        }

        @Test
        @DisplayName("update: a car id on a motorcycle sale is rejected instead of throwing NPE")
        void updateCarIdOnMotorcycleSale() {
            Sale sale = new Sale();
            sale.setMotorcycle(motorcycle(MotorcycleStatus.SOLD));
            sale.setSalePrice(new BigDecimal("8000"));
            when(saleRepository.findById(5L)).thenReturn(Optional.of(sale));

            SaleRequest withCar = SaleRequest.builder().carId(3L).clientId(1L).employeeId(2L)
                    .saleDate(LocalDateTime.now()).salePrice(new BigDecimal("1")).build();

            assertThatThrownBy(() -> service.updateSale(5L, withCar))
                    .hasFieldOrPropertyWithValue("errorCode", "IMMUTABLE_VEHICLE");
        }

        @Test
        @DisplayName("delete: reverts the motorcycle to AVAILABLE and decrements the client's purchases")
        void deleteRevertsMotorcycle() {
            Motorcycle moto = motorcycle(MotorcycleStatus.SOLD);
            Client c = client();
            c.setTotalPurchases(2);
            Sale sale = new Sale();
            sale.setMotorcycle(moto);
            sale.setClient(c);
            when(saleRepository.findById(5L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForMotorcycle(org.mockito.ArgumentMatchers.eq(7L), any())).thenReturn(false);

            service.deleteSale(5L);

            assertThat(moto.getStatus()).isEqualTo(MotorcycleStatus.AVAILABLE);
            assertThat(c.getTotalPurchases()).isEqualTo(1);
            verify(saleRepository).delete(sale);
        }

        @Test
        @DisplayName("delete: ledger entries for the motorcycle block deletion")
        void deleteBlockedByLedger() {
            Sale sale = new Sale();
            sale.setMotorcycle(motorcycle(MotorcycleStatus.SOLD));
            sale.setClient(client());
            when(saleRepository.findById(5L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForMotorcycle(org.mockito.ArgumentMatchers.eq(7L), any())).thenReturn(true);

            assertThatThrownBy(() -> service.deleteSale(5L))
                    .hasFieldOrPropertyWithValue("errorCode", "HAS_FINANCIAL_TRANSACTIONS");
            verify(saleRepository, never()).delete(any(com.wheelshiftpro.entity.Sale.class));
        }

        private Long eqL(long v) {
            return org.mockito.ArgumentMatchers.eq(v);
        }
    }
}
