package com.wheelshiftpro.it;

import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.FinancialTransactionResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.PaymentMethod;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.FinancialTransactionService;
import com.wheelshiftpro.service.SaleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Sales on MySQL: parallel sales of one vehicle (issue 018) and the sale's ledger row (issue 021). */
@DisplayName("Sales, concurrency and the ledger on MySQL")
class SalesAndLedgerIT extends IntegrationTestBase {

    @Autowired
    SaleService saleService;

    @Autowired
    FinancialTransactionService transactionService;

    @Autowired
    StorageLocationRepository locationRepository;

    private SaleRequest saleOf(Motorcycle motorcycle, Client client, Employee employee, PaymentMethod method) {
        SaleRequest request = new SaleRequest();
        request.setMotorcycleId(motorcycle.getId());
        request.setClientId(client.getId());
        request.setEmployeeId(employee.getId());
        request.setSaleDate(LocalDateTime.now().minusMinutes(1));
        request.setSalePrice(new BigDecimal("6000"));
        request.setPaymentMethod(method);
        return request;
    }

    @Test
    @DisplayName("two parallel sales of one motorcycle: exactly one succeeds and its slot is freed once")
    void parallelSalesOfOneMotorcycle() throws Exception {
        record Fixture(StorageLocation location, Motorcycle motorcycle, Client a, Client b, Employee seller) {}
        Fixture f = committed(() -> {
            StorageLocation location = location(10, 0, 2); // 2 motorcycles parked, so a double release shows
            return new Fixture(location, motorcycle(location, MotorcycleStatus.AVAILABLE, "5000"),
                    client(), client(), employee());
        });

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<SaleResponse>> results = new ArrayList<>();
        for (Client buyer : List.of(f.a(), f.b())) {
            Callable<SaleResponse> sell = () -> {
                start.await();
                return saleService.createSale(saleOf(f.motorcycle(), buyer, f.seller(), PaymentMethod.CASH));
            };
            results.add(pool.submit(sell));
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        int succeeded = 0;
        for (Future<SaleResponse> result : results) {
            try {
                result.get();
                succeeded++;
            } catch (java.util.concurrent.ExecutionException e) {
                // the loser sees the vehicle sold, a stale version, or the unique key — never a second sale
                assertThat(e.getCause()).isInstanceOfAny(BusinessException.class,
                        ObjectOptimisticLockingFailureException.class, DataIntegrityViolationException.class);
            }
        }

        assertThat(succeeded).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sales WHERE motorcycle_id = ?", Long.class,
                f.motorcycle().getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM motorcycles WHERE id = ?", String.class,
                f.motorcycle().getId())).isEqualTo("SOLD");
        assertThat(jdbc.queryForObject("SELECT current_motorcycle_count FROM storage_locations WHERE id = ?",
                Integer.class, f.location().getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("parallel check-ins never fill a location beyond its capacity")
    void atomicSlots() throws Exception {
        StorageLocation location = committed(() -> location(3, 0, 0));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return committed(() -> locationRepository.occupyCarSlot(location.getId()));
            }));
        }
        start.countDown();
        int taken = 0;
        for (Future<Integer> result : results) {
            taken += result.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(taken).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT current_car_count FROM storage_locations WHERE id = ?",
                Integer.class, location.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("a sale creates one ledger row, found by sale and by payment method")
    void ledgerRow() {
        record Fixture(Motorcycle motorcycle, Client client, Employee seller) {}
        Fixture f = committed(() -> new Fixture(motorcycle(location(10, 0, 1), MotorcycleStatus.AVAILABLE, "5000"),
                client(), employee()));

        SaleResponse sale = saleService.createSale(saleOf(f.motorcycle(), f.client(), f.seller(), PaymentMethod.LOAN));

        PageResponse<FinancialTransactionResponse> bySale = transactionService.getTransactionsBySaleId(sale.getId(), 0, 10);
        assertThat(bySale.getTotalElements()).isEqualTo(1);
        FinancialTransactionResponse row = bySale.getContent().get(0);
        assertThat(row.getAmount()).isEqualByComparingTo("6000");

        PageResponse<FinancialTransactionResponse> byMethod =
                transactionService.getTransactionsByPaymentMethod(PaymentMethod.LOAN, 0, 1000);
        assertThat(byMethod.getContent()).extracting(FinancialTransactionResponse::getId).contains(row.getId());
    }

    @Test
    @DisplayName("a car can be sold once (uk_sale_car), even when the status check is bypassed")
    void carSoldOnce() {
        record Fixture(Car car, Client client, Employee seller) {}
        Fixture f = committed(() -> new Fixture(car(location(10, 1, 0), CarStatus.AVAILABLE, "8000"), client(), employee()));
        SaleRequest request = new SaleRequest();
        request.setCarId(f.car().getId());
        request.setClientId(f.client().getId());
        request.setEmployeeId(f.seller().getId());
        request.setSaleDate(LocalDateTime.now().minusMinutes(1));
        request.setSalePrice(new BigDecimal("9000"));
        saleService.createSale(request);

        // put the car back on sale behind the service's back: the unique key still refuses a second sale
        jdbc.update("UPDATE cars SET status = 'AVAILABLE' WHERE id = ?", f.car().getId());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> saleService.createSale(request))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sales WHERE car_id = ?", Long.class, f.car().getId()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("deleting a car sale removes it, and the car can be sold again")
    void carSaleDeleted() {
        record Fixture(Car car, Client client, Employee seller) {}
        Fixture f = committed(() -> new Fixture(car(location(10, 1, 0), CarStatus.AVAILABLE, "8000"), client(), employee()));
        SaleRequest request = new SaleRequest();
        request.setCarId(f.car().getId());
        request.setClientId(f.client().getId());
        request.setEmployeeId(f.seller().getId());
        request.setSaleDate(LocalDateTime.now().minusMinutes(1));
        request.setSalePrice(new BigDecimal("9000"));

        saleService.deleteSale(saleService.createSale(request).getId());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sales WHERE car_id = ?", Long.class, f.car().getId()))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM cars WHERE id = ?", String.class, f.car().getId()))
                .isEqualTo("AVAILABLE");
        assertThat(saleService.createSale(request).getId()).isNotNull();
    }
}
