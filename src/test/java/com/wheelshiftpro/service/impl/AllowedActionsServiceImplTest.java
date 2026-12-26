package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.ClientResponse;
import com.wheelshiftpro.dto.response.FinancialTransactionResponse;
import com.wheelshiftpro.dto.response.InquiryResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.security.RecordAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AllowedActionsServiceImplTest {

    @Mock CarRepository carRepository;
    @Mock MotorcycleRepository motorcycleRepository;
    @Mock RecordAccess recordAccess;

    @InjectMocks AllowedActionsServiceImpl service;

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void as(long id, RoleType role) {
        Employee e = Employee.builder()
                .email("e" + id + "@wheelshift.com")
                .passwordHash("x")
                .status(EmployeeStatus.ACTIVE)
                .roles(new HashSet<>(Set.of(Role.builder().name(role).build())))
                .build();
        e.setId(id);
        EmployeeUserDetails details = new EmployeeUserDetails(e);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    @Nested
    @DisplayName("records shared with WRITE")
    class SharedForWriting {

        @Test
        @DisplayName("a WRITE grant adds EDIT and nothing else that needs the permission")
        void writeGrantAddsEdit() {
            as(1, RoleType.INSPECTOR);
            when(recordAccess.canWrite(anyString(), eq(7L))).thenReturn(true);

            assertThat(service.forCar(CarResponse.builder().id(7L).status(CarStatus.AVAILABLE).build()))
                    .containsExactly("EDIT", "CREATE_INSPECTION");
            assertThat(service.forInquiry(InquiryResponse.builder().id(7L).status(InquiryStatus.OPEN).build()))
                    .containsExactly("EDIT");
            assertThat(service.forReservation(
                    ReservationResponse.builder().id(7L).status(ReservationStatus.CONFIRMED).build()))
                    .containsExactly("EDIT");
            assertThat(service.forClient(ClientResponse.builder().id(7L).build())).containsExactly("EDIT");
            assertThat(service.forSale(SaleResponse.builder().id(7L).build())).containsExactly("EDIT");
            assertThat(service.forTransaction(FinancialTransactionResponse.builder().id(7L)
                    .transactionType(TransactionType.REPAIR).build())).containsExactly("EDIT");
        }

        @Test
        @DisplayName("without a grant, and on the ledger row of a sale, nothing can be edited")
        void nothingToEdit() {
            as(1, RoleType.INSPECTOR);
            assertThat(service.forClient(ClientResponse.builder().id(7L).build())).isEmpty();

            as(1, RoleType.SUPER_ADMIN);
            assertThat(service.forTransaction(FinancialTransactionResponse.builder().id(7L)
                    .transactionType(TransactionType.SALE).build())).isEmpty();
            assertThat(service.forClient(ClientResponse.builder().id(7L).build())).containsExactly("EDIT");
        }
    }

    @Nested
    @DisplayName("cars")
    class Cars {

        @Test
        @DisplayName("store manager on AVAILABLE car: edit, move, → MAINTENANCE, inspect; no delete")
        void storeManagerAvailable() {
            as(1, RoleType.STORE_MANAGER);

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.AVAILABLE).build()))
                    .containsExactly("EDIT", "MOVE", "CHANGE_STATUS:MAINTENANCE", "CREATE_INSPECTION");
        }

        @Test
        @DisplayName("admin on RESERVED car: no manual status change, no delete")
        void adminReserved() {
            as(1, RoleType.ADMIN);

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.RESERVED).build()))
                    .contains("EDIT", "MOVE", "CREATE_INQUIRY", "CREATE_INSPECTION")
                    .doesNotContain("DELETE", "CREATE_RESERVATION")
                    .noneMatch(a -> a.startsWith("CHANGE_STATUS"));
        }

        @Test
        @DisplayName("SOLD car is read-only for everyone")
        void soldReadOnly() {
            as(1, RoleType.SUPER_ADMIN);

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.SOLD).build())).isEmpty();
        }

        @Test
        @DisplayName("sales on AVAILABLE car: can reserve and create inquiry, cannot edit")
        void salesAvailable() {
            as(1, RoleType.SALES);

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.AVAILABLE).build()))
                    .containsExactly("CREATE_RESERVATION", "CREATE_INQUIRY");
        }

        @Test
        @DisplayName("actions follow permissions: INSPECTOR with a custom cars:write grant may edit and move")
        void customGrantAddsActions() {
            com.wheelshiftpro.security.RbacTestSupport.authenticate(
                    com.wheelshiftpro.security.RbacTestSupport.employee(1L, RoleType.INSPECTOR), "cars:write");

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.AVAILABLE).build()))
                    .containsExactly("EDIT", "MOVE", "CHANGE_STATUS:MAINTENANCE", "CREATE_INSPECTION");
        }

        @Test
        @DisplayName("finance has no actions on a car")
        void financeNothing() {
            as(1, RoleType.FINANCE);

            assertThat(service.forCar(CarResponse.builder().status(CarStatus.AVAILABLE).build())).isEmpty();
        }
    }

    @Test
    @DisplayName("motorcycle in MAINTENANCE: manual statuses exclude RESERVED, SOLD and current")
    void motorcycleManualStatuses() {
        as(1, RoleType.STORE_MANAGER);

        assertThat(service.forMotorcycle(MotorcycleResponse.builder().status(MotorcycleStatus.MAINTENANCE).build()))
                .contains("CHANGE_STATUS:AVAILABLE", "CHANGE_STATUS:DAMAGED")
                .doesNotContain("CHANGE_STATUS:RESERVED", "CHANGE_STATUS:SOLD", "CHANGE_STATUS:MAINTENANCE");
    }

    @Nested
    @DisplayName("inquiries")
    class Inquiries {

        @Test
        @DisplayName("OPEN inquiry with AVAILABLE car: transitions and convert offered")
        void openAvailable() {
            as(1, RoleType.SALES);
            Car car = new Car();
            car.setStatus(CarStatus.AVAILABLE);
            when(carRepository.findById(9L)).thenReturn(Optional.of(car));

            assertThat(service.forInquiry(InquiryResponse.builder().status(InquiryStatus.OPEN).carId(9L).build()))
                    .containsExactly("EDIT", "ASSIGN", "CHANGE_STATUS:IN_PROGRESS", "CHANGE_STATUS:CLOSED",
                            "CONVERT_TO_RESERVATION", "SCORE_LEAD");
        }

        @Test
        @DisplayName("RESPONDED only offered once response text exists")
        void respondedNeedsResponse() {
            as(1, RoleType.SALES);

            assertThat(service.forInquiry(InquiryResponse.builder().status(InquiryStatus.IN_PROGRESS).build()))
                    .doesNotContain("CHANGE_STATUS:RESPONDED");
            assertThat(service.forInquiry(InquiryResponse.builder()
                    .status(InquiryStatus.IN_PROGRESS).response("We can offer a test drive").build()))
                    .contains("CHANGE_STATUS:RESPONDED");
        }

        @Test
        @DisplayName("convert not offered when the vehicle is not AVAILABLE")
        void convertNeedsAvailableVehicle() {
            as(1, RoleType.SALES);
            Car car = new Car();
            car.setStatus(CarStatus.RESERVED);
            when(carRepository.findById(9L)).thenReturn(Optional.of(car));

            assertThat(service.forInquiry(InquiryResponse.builder().status(InquiryStatus.OPEN).carId(9L).build()))
                    .doesNotContain("CONVERT_TO_RESERVATION");
        }

        @Test
        @DisplayName("CLOSED inquiry: only lead scoring and admin delete")
        void closed() {
            as(1, RoleType.ADMIN);

            assertThat(service.forInquiry(InquiryResponse.builder().status(InquiryStatus.CLOSED).build()))
                    .containsExactly("SCORE_LEAD", "DELETE");
        }
    }

    @Nested
    @DisplayName("reservations")
    class Reservations {

        @Test
        @DisplayName("CONFIRMED + deposit paid → convert to sale offered")
        void convertOffered() {
            as(1, RoleType.SALES);

            assertThat(service.forReservation(ReservationResponse.builder()
                    .status(ReservationStatus.CONFIRMED).depositPaid(true).depositAmount(BigDecimal.TEN).build()))
                    .containsExactly("EDIT", "CANCEL", "MARK_DEPOSIT_UNPAID", "CONVERT_TO_SALE");
        }

        @Test
        @DisplayName("PENDING reservation cannot be converted yet")
        void pendingNoConvert() {
            as(1, RoleType.SALES);

            assertThat(service.forReservation(ReservationResponse.builder()
                    .status(ReservationStatus.PENDING).depositPaid(true).build()))
                    .doesNotContain("CONVERT_TO_SALE");
        }

        @Test
        @DisplayName("finance may only update the deposit")
        void financeDepositOnly() {
            as(1, RoleType.FINANCE);

            assertThat(service.forReservation(ReservationResponse.builder()
                    .status(ReservationStatus.CONFIRMED).depositPaid(false).build()))
                    .containsExactly("MARK_DEPOSIT_PAID");
        }

        @Test
        @DisplayName("EXPIRED reservation has no actions")
        void expired() {
            as(1, RoleType.ADMIN);

            assertThat(service.forReservation(ReservationResponse.builder()
                    .status(ReservationStatus.EXPIRED).depositPaid(true).build())).isEmpty();
        }
    }

    @Nested
    @DisplayName("tasks")
    class Tasks {

        @Test
        @DisplayName("assignee: TODO → IN_PROGRESS only; no assign/delete")
        void assignee() {
            as(7, RoleType.SALES);

            assertThat(service.forTask(TaskResponse.builder().status(TaskStatus.TODO).assigneeId(7L).build()))
                    .containsExactly("EDIT", "CHANGE_STATUS:IN_PROGRESS");
        }

        @Test
        @DisplayName("assignee cannot approve their own task (REVIEW → DONE)")
        void assigneeCannotApprove() {
            as(7, RoleType.INSPECTOR);

            assertThat(service.forTask(TaskResponse.builder().status(TaskStatus.REVIEW).assigneeId(7L).build()))
                    .containsExactly("EDIT");
        }

        @Test
        @DisplayName("manager: any status, assign, delete unless DONE")
        void manager() {
            as(1, RoleType.STORE_MANAGER);

            assertThat(service.forTask(TaskResponse.builder().status(TaskStatus.REVIEW).assigneeId(7L).build()))
                    .containsExactly("EDIT", "CHANGE_STATUS:TODO", "CHANGE_STATUS:IN_PROGRESS",
                            "CHANGE_STATUS:DONE", "ASSIGN", "DELETE");
            assertThat(service.forTask(TaskResponse.builder().status(TaskStatus.DONE).build()))
                    .doesNotContain("DELETE");
        }

        @Test
        @DisplayName("unrelated employee: nothing")
        void unrelated() {
            as(8, RoleType.SALES);

            assertThat(service.forTask(TaskResponse.builder().status(TaskStatus.TODO).assigneeId(7L).build()))
                    .isEmpty();
        }
    }
}
