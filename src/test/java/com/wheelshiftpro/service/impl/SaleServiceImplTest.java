package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.entity.*;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.SaleMapper;
import com.wheelshiftpro.repository.*;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.ClientService;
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
@DisplayName("SaleServiceImpl")
class SaleServiceImplTest {

    @Mock
    private SaleRepository saleRepository;

    @Mock
    private CarRepository carRepository;

    @Mock
    private ClientRepository clientRepository;

    @Mock
    private EmployeeRepository employeeRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private StorageLocationRepository storageLocationRepository;

    @Mock
    private FinancialTransactionRepository financialTransactionRepository;

    @Mock
    private SaleMapper saleMapper;

    @Mock
    private ClientService clientService;

    @Mock
    private AuditService auditService;

    @Mock
    private com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;

    @Mock
    private com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;

    @InjectMocks
    private SaleServiceImpl saleService;

    /** The atomic slot updates succeed unless a test says otherwise (the in-memory capacity check still applies). */
    @org.junit.jupiter.api.BeforeEach
    void atomicSlotUpdatesSucceed() {
        org.mockito.Mockito.lenient().when(storageLocationRepository.occupyCarSlot(org.mockito.ArgumentMatchers.any())).thenReturn(1);
        org.mockito.Mockito.lenient().when(storageLocationRepository.occupyMotorcycleSlot(org.mockito.ArgumentMatchers.any())).thenReturn(1);
    }

    private Car car;
    private Client client;
    private Employee employee;
    private Sale sale;
    private SaleRequest request;
    private StorageLocation location;

    @BeforeEach
    void setUp() {
        location = new StorageLocation();
        location.setId(1L);
        location.setCurrentCarCount(5);
        location.setTotalCapacity(10);

        car = new Car();
        car.setId(1L);
        car.setStatus(CarStatus.AVAILABLE);
        car.setVinNumber("TEST123VIN");
        car.setStorageLocation(location);

        client = new Client();
        client.setId(1L);
        client.setName("John Doe");
        client.setTotalPurchases(0);

        employee = new Employee();
        employee.setId(1L);
        employee.setName("Jane Smith");

        sale = new Sale();
        sale.setId(1L);
        sale.setCar(car);
        sale.setClient(client);
        sale.setEmployee(employee);
        sale.setSalePrice(new BigDecimal("25000.00"));
        sale.setCommissionRate(new BigDecimal("5.0"));
        sale.setSaleDate(LocalDateTime.now());

        request = new SaleRequest();
        request.setCarId(1L);
        request.setClientId(1L);
        request.setEmployeeId(1L);
        request.setSalePrice(new BigDecimal("25000.00"));
        request.setCommissionRate(new BigDecimal("5.0"));
        request.setSaleDate(LocalDateTime.now());
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    @DisplayName("createSale")
    class CreateSale {

        @Test
        @DisplayName("should create sale successfully with all side effects")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(List.of());
            when(saleRepository.save(any(Sale.class))).thenReturn(sale);
            when(financialTransactionRepository.save(any(FinancialTransaction.class))).thenReturn(new FinancialTransaction());
            when(saleMapper.toResponse(sale)).thenReturn(new SaleResponse());

            SaleResponse result = saleService.createSale(request);

            assertThat(result).isNotNull();
            verify(carRepository).save(car);
            assertThat(car.getStatus()).isEqualTo(CarStatus.SOLD);
            verify(storageLocationRepository).releaseCarSlot(any());
            assertThat(location.getCurrentCarCount()).isEqualTo(4);
            verify(clientService).incrementPurchaseCount(eq(1L), any(java.time.LocalDate.class));
            verify(financialTransactionRepository).save(any(FinancialTransaction.class));
            verify(auditService).log(eq(AuditCategory.SALE), eq(1L), eq("CREATE"), eq(AuditLevel.CRITICAL),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("should throw exception when sale price is zero")
        void salePriceZero_throws() {
            request.setSalePrice(BigDecimal.ZERO);

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Sale price must be greater than 0");
        }

        @Test
        @DisplayName("should throw exception when sale price is negative")
        void salePriceNegative_throws() {
            request.setSalePrice(new BigDecimal("-1000.00"));

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Sale price must be greater than 0");
        }

        @Test
        @DisplayName("should throw exception when sale price is null")
        void salePriceNull_throws() {
            request.setSalePrice(null);

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Sale price must be greater than 0");
        }

        @Test
        @DisplayName("should throw exception when sale date is in the future")
        void saleDateInFuture_throws() {
            request.setSaleDate(LocalDateTime.now().plusDays(1));

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Sale date cannot be in the future");
        }

        @Test
        @DisplayName("should throw exception when car not found")
        void carNotFound_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Car");
        }

        @Test
        @DisplayName("should throw exception when car is already sold")
        void carAlreadySold_throws() {
            car.setStatus(CarStatus.SOLD);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("already sold");
        }

        @Test
        @DisplayName("should throw exception when client not found")
        void clientNotFound_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Client");
        }

        @Test
        @DisplayName("should throw exception when employee not found")
        void employeeNotFound_throws() {
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Employee");
        }

        @Test
        @DisplayName("should calculate commission correctly")
        void commissionCalculated() {
            setUpAuthenticatedEmployee(1L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(List.of());
            when(saleRepository.save(any(Sale.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(financialTransactionRepository.save(any(FinancialTransaction.class))).thenReturn(new FinancialTransaction());
            when(saleMapper.toResponse(any())).thenReturn(new SaleResponse());

            saleService.createSale(request);

            ArgumentCaptor<Sale> captor = ArgumentCaptor.forClass(Sale.class);
            verify(saleRepository).save(captor.capture());
            Sale saved = captor.getValue();
            assertThat(saved.getTotalCommission()).isNotNull();
            assertThat(saved.getTotalCommission()).isEqualByComparingTo(new BigDecimal("1250.00"));
        }

        @Test
        @DisplayName("should update active reservation status to confirmed")
        void activeReservationUpdated() {
            setUpAuthenticatedEmployee(1L);
            Reservation reservation = new Reservation();
            reservation.setId(1L);
            reservation.setStatus(ReservationStatus.PENDING);

            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(List.of(reservation));
            when(reservationRepository.save(reservation)).thenReturn(reservation);
            when(saleRepository.save(any(Sale.class))).thenReturn(sale);
            when(financialTransactionRepository.save(any(FinancialTransaction.class))).thenReturn(new FinancialTransaction());
            when(saleMapper.toResponse(sale)).thenReturn(new SaleResponse());

            saleService.createSale(request);

            verify(reservationRepository).save(reservation);
            assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.FULFILLED);
        }

        @Test
        @DisplayName("should create financial transaction with correct details")
        void financialTransactionCreated() {
            setUpAuthenticatedEmployee(1L);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(List.of());
            when(saleRepository.save(any(Sale.class))).thenReturn(sale);
            when(financialTransactionRepository.save(any(FinancialTransaction.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(saleMapper.toResponse(sale)).thenReturn(new SaleResponse());

            saleService.createSale(request);

            ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
            verify(financialTransactionRepository).save(captor.capture());
            FinancialTransaction transaction = captor.getValue();
            assertThat(transaction.getCar()).isEqualTo(car);
            assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.SALE);
            assertThat(transaction.getAmount()).isEqualByComparingTo(new BigDecimal("25000.00"));
        }

        @Test
        @DisplayName("should handle sale with no storage location")
        void noStorageLocation_noError() {
            setUpAuthenticatedEmployee(1L);
            car.setStorageLocation(null);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(carRepository.save(car)).thenReturn(car);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L), anyCollection())).thenReturn(List.of());
            when(saleRepository.save(any(Sale.class))).thenReturn(sale);
            when(financialTransactionRepository.save(any(FinancialTransaction.class))).thenReturn(new FinancialTransaction());
            when(saleMapper.toResponse(sale)).thenReturn(new SaleResponse());

            saleService.createSale(request);

            verify(storageLocationRepository, never()).releaseCarSlot(any());
        }
    }

    @Nested
    @DisplayName("createSale - issue 015")
    class CreateSaleRules {

        @Test
        @DisplayName("an inactive employee cannot be credited with a sale (409 EMPLOYEE_NOT_ACTIVE)")
        void inactiveEmployee_throws() {
            employee.setStatus(com.wheelshiftpro.enums.EmployeeStatus.INACTIVE);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));

            assertThatThrownBy(() -> saleService.createSale(request))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "EMPLOYEE_NOT_ACTIVE");
            verify(saleRepository, never()).save(any());
            assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);
        }

        @Test
        @DisplayName("the SALE ledger row is linked to the sale; lastPurchase follows the sale date")
        void ledgerRowLinked() {
            setUpAuthenticatedEmployee(1L);
            LocalDateTime saleDate = LocalDateTime.now().minusDays(3);
            request.setSaleDate(saleDate);
            sale.setPaymentMethod(com.wheelshiftpro.enums.PaymentMethod.LOAN);
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(saleRepository.save(sale)).thenReturn(sale);

            saleService.createSale(request);

            ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
            verify(financialTransactionRepository).save(captor.capture());
            assertThat(captor.getValue().getSale()).isSameAs(sale);
            assertThat(captor.getValue().getPaymentMethod()).isEqualTo(sale.getPaymentMethod());
            assertThat(captor.getValue().getTransactionDate()).isEqualTo(saleDate);
            verify(clientService).incrementPurchaseCount(1L, saleDate.toLocalDate());
        }

        @Test
        @DisplayName("SALE_COMPLETED goes to active finance employees and the seller (issue 027)")
        void saleCompletedNotified() {
            setUpAuthenticatedEmployee(99L);
            Employee finance = new Employee();
            finance.setId(30L);
            when(employeeRepository.findByRoles_NameAndStatus(com.wheelshiftpro.enums.rbac.RoleType.FINANCE,
                    com.wheelshiftpro.enums.EmployeeStatus.ACTIVE)).thenReturn(List.of(finance));
            when(carRepository.findById(1L)).thenReturn(Optional.of(car));
            when(clientRepository.findById(1L)).thenReturn(Optional.of(client));
            when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
            when(saleMapper.toEntity(request)).thenReturn(sale);
            when(saleRepository.save(sale)).thenReturn(sale);

            saleService.createSale(request);

            verify(notificationEventHelper).notifyAfterCommit(eq(List.of(30L, 1L)),
                    eq(com.wheelshiftpro.enums.notifications.NotificationEventType.SALE_COMPLETED),
                    eq("Sale"), eq(1L), anyMap());
        }
    }

    @Nested
    @DisplayName("updateSale")
    class UpdateSale {

        @Test
        @DisplayName("should update sale successfully")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            request.setCarId(1L); // Same car ID
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(saleRepository.save(sale)).thenReturn(sale);
            when(saleMapper.toResponse(sale)).thenReturn(new SaleResponse());

            SaleResponse result = saleService.updateSale(1L, request);

            assertThat(result).isNotNull();
            verify(saleMapper).updateEntityFromRequest(request, sale);
            verify(saleRepository).save(sale);
            verify(auditService).log(eq(AuditCategory.SALE), eq(1L), eq("UPDATE"), eq(AuditLevel.HIGH),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("changing only the commission rate recalculates totalCommission")
        void rateOnly_commissionRecalculated() {
            setUpAuthenticatedEmployee(1L);
            sale.setSalePrice(new BigDecimal("100000"));
            sale.setCommissionRate(new BigDecimal("5"));
            sale.calculateCommission();
            SaleRequest rateOnly = SaleRequest.builder().commissionRate(new BigDecimal("10")).build();
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            doAnswer(inv -> {
                sale.setCommissionRate(new BigDecimal("10"));
                return null;
            }).when(saleMapper).updateEntityFromRequest(rateOnly, sale);
            when(saleRepository.save(sale)).thenReturn(sale);

            saleService.updateSale(1L, rateOnly);

            assertThat(sale.getTotalCommission()).isEqualByComparingTo("10000");
        }

        @Test
        @DisplayName("a price or date change updates the linked SALE ledger row")
        void priceChange_syncsLedgerRow() {
            setUpAuthenticatedEmployee(1L);
            sale.setSalePrice(new BigDecimal("100000"));
            LocalDateTime newDate = LocalDateTime.now().minusDays(2);
            FinancialTransaction row = FinancialTransaction.builder().sale(sale).transactionType(TransactionType.SALE)
                    .amount(new BigDecimal("100000")).transactionDate(LocalDateTime.now().minusDays(5)).build();
            SaleRequest edit = SaleRequest.builder().salePrice(new BigDecimal("90000")).saleDate(newDate).build();
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            doAnswer(inv -> {
                sale.setSalePrice(new BigDecimal("90000"));
                sale.setSaleDate(newDate);
                return null;
            }).when(saleMapper).updateEntityFromRequest(edit, sale);
            when(saleRepository.save(sale)).thenReturn(sale);
            when(financialTransactionRepository.findBySaleId(1L)).thenReturn(List.of(row));
            when(saleRepository.findLatestSaleDateForClient(eq(1L), anyLong())).thenReturn(newDate);

            saleService.updateSale(1L, edit);

            assertThat(row.getAmount()).isEqualByComparingTo("90000");
            assertThat(row.getTransactionDate()).isEqualTo(newDate);
            verify(financialTransactionRepository).save(row);
            assertThat(client.getLastPurchase()).isEqualTo(newDate.toLocalDate());
        }

        @Test
        @DisplayName("a future sale date is refused on update (409 INVALID_SALE_DATE)")
        void futureDate_throws() {
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            SaleRequest edit = SaleRequest.builder().saleDate(LocalDateTime.now().plusDays(1)).build();

            assertThatThrownBy(() -> saleService.updateSale(1L, edit))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "INVALID_SALE_DATE");
            verify(saleRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw exception when trying to change car")
        void changingCar_throws() {
            request.setCarId(2L);
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));

            assertThatThrownBy(() -> saleService.updateSale(1L, request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("Cannot change car after sale is recorded");
        }

        @Test
        @DisplayName("should throw exception when sale not found")
        void saleNotFound_throws() {
            when(saleRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> saleService.updateSale(1L, request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Sale");
        }
    }

    @Nested
    @DisplayName("deleteSale")
    class DeleteSale {

        @Test
        @DisplayName("should delete sale and revert car status")
        void happyPath() {
            setUpAuthenticatedEmployee(1L);
            client.setTotalPurchases(1);
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);
            when(carRepository.save(car)).thenReturn(car);
            when(clientRepository.save(client)).thenReturn(client);

            saleService.deleteSale(1L);

            verify(carRepository).save(car);
            assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);
            verify(clientRepository).save(client);
            assertThat(client.getTotalPurchases()).isEqualTo(0);
            verify(saleRepository).delete(sale);
            verify(auditService).log(eq(AuditCategory.SALE), eq(1L), eq("DELETE"), eq(AuditLevel.CRITICAL),
                    any(Employee.class), anyString());
        }

        @Test
        @DisplayName("the vehicle goes back into stock: it takes its slot at the location again")
        void restoresLocationCount() {
            setUpAuthenticatedEmployee(1L);
            client.setTotalPurchases(1);
            car.setStatus(CarStatus.SOLD);
            location.setCurrentCarCount(4);
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);

            saleService.deleteSale(1L);

            assertThat(location.getCurrentCarCount()).isEqualTo(5);
            assertThat(car.getStatus()).isEqualTo(CarStatus.AVAILABLE);
            verify(storageLocationRepository).occupyCarSlot(any());
        }

        @Test
        @DisplayName("location filled up since the sale → 409 LOCATION_FULL and the sale is kept")
        void locationFullRejected() {
            car.setStatus(CarStatus.SOLD);
            location.setTotalCapacity(5);
            location.setCurrentCarCount(5);
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);

            assertThatThrownBy(() -> saleService.deleteSale(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "LOCATION_FULL");
            assertThat(car.getStatus()).isEqualTo(CarStatus.SOLD);
            verify(saleRepository, never()).delete(any(com.wheelshiftpro.entity.Sale.class));
        }

        @Test
        @DisplayName("removes the sale's own SALE ledger row; only post-sale rows block")
        void deletesOwnSaleLedgerRow() {
            setUpAuthenticatedEmployee(1L);
            client.setTotalPurchases(1);
            FinancialTransaction own = FinancialTransaction.builder().transactionType(TransactionType.SALE).build();
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);
            when(financialTransactionRepository.findByCarIdAndTransactionType(1L, TransactionType.SALE))
                    .thenReturn(List.of(own));
            Reservation consumed = new Reservation();
            consumed.setStatus(ReservationStatus.FULFILLED);
            when(reservationRepository.findByCarIdAndStatusIn(eq(1L),
                    org.mockito.ArgumentMatchers.argThat(statuses -> statuses.contains(ReservationStatus.FULFILLED))))
                    .thenReturn(List.of(consumed));

            saleService.deleteSale(1L);

            verify(financialTransactionRepository).deleteAll(List.of(own));
            assertThat(consumed.getStatus()).isEqualTo(ReservationStatus.CANCELLED); // car can be reserved again
            verify(saleRepository).delete(sale);
        }

        @Test
        @DisplayName("deletes the rows linked by sale_id and recomputes lastPurchase from the remaining sales")
        void deletesLinkedRowAndRecomputesLastPurchase() {
            setUpAuthenticatedEmployee(1L);
            client.setTotalPurchases(2);
            client.setLastPurchase(java.time.LocalDate.now());
            LocalDateTime earlier = LocalDateTime.now().minusMonths(2);
            FinancialTransaction linked = FinancialTransaction.builder().sale(sale).transactionType(TransactionType.SALE).build();
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);
            when(financialTransactionRepository.findBySaleId(1L)).thenReturn(List.of(linked));
            when(saleRepository.findLatestSaleDateForClient(1L, 1L)).thenReturn(earlier);

            saleService.deleteSale(1L);

            verify(financialTransactionRepository).deleteAll(List.of(linked));
            verify(financialTransactionRepository, never()).findByCarIdAndTransactionType(any(), any());
            assertThat(client.getTotalPurchases()).isEqualTo(1);
            assertThat(client.getLastPurchase()).isEqualTo(earlier.toLocalDate());
            verify(clientRepository).save(client);
        }

        @Test
        @DisplayName("should throw exception when financial transactions exist")
        void hasFinancialTransactions_throws() {
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(true);

            assertThatThrownBy(() -> saleService.deleteSale(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("financial transactions");
        }

        @Test
        @DisplayName("should throw exception when sale not found")
        void saleNotFound_throws() {
            when(saleRepository.findById(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> saleService.deleteSale(1L))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("Sale");
        }

        @Test
        @DisplayName("should handle client with zero purchases gracefully")
        void zeroPurchases_noDecrement() {
            setUpAuthenticatedEmployee(1L);
            client.setTotalPurchases(0);
            when(saleRepository.findById(1L)).thenReturn(Optional.of(sale));
            when(financialTransactionRepository.existsPostSaleActivityForCar(eq(1L), any())).thenReturn(false);
            when(carRepository.save(car)).thenReturn(car);

            saleService.deleteSale(1L);

            verify(clientRepository, never()).save(client);
        }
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
