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
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.security.RecordAccess;
import com.wheelshiftpro.service.AllowedActionsService;
import com.wheelshiftpro.service.TaskTransitions;
import com.wheelshiftpro.service.VehicleStatusRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Each action requires the same permission as the endpoint that performs it (see the {@code @PreAuthorize}
 * of that endpoint), read from the current employee's authorities — so roles, custom grants and the UI
 * buttons always agree with the server. State rules mirror BUSINESS_LOGIC.md and the service validations.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllowedActionsServiceImpl implements AllowedActionsService {

    /** Manual vehicle status changes: the same sets the services enforce (RESERVED/SOLD only via workflows). */
    private static final Set<CarStatus> MANUAL_CAR_STATUSES = VehicleStatusRules.MANUAL_CAR_STATUSES;
    private static final Set<MotorcycleStatus> MANUAL_MOTORCYCLE_STATUSES = VehicleStatusRules.MANUAL_MOTORCYCLE_STATUSES;

    /** BL 9.3 — mirrors InquiryServiceImpl#validateInquiryStatusTransition. */
    private static final Map<InquiryStatus, Set<InquiryStatus>> INQUIRY_TRANSITIONS = Map.of(
            InquiryStatus.OPEN, EnumSet.of(InquiryStatus.IN_PROGRESS, InquiryStatus.CLOSED),
            InquiryStatus.IN_PROGRESS, EnumSet.of(InquiryStatus.RESPONDED, InquiryStatus.CLOSED),
            InquiryStatus.RESPONDED, EnumSet.of(InquiryStatus.CLOSED),
            InquiryStatus.CLOSED, EnumSet.noneOf(InquiryStatus.class));

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final RecordAccess recordAccess;

    // ── Vehicles ─────────────────────────────────────────────────────────────

    @Override
    public List<String> forCar(CarResponse car) {
        Set<String> perms = currentPermissions();
        CarStatus status = car.getStatus();
        List<String> actions = new ArrayList<>();
        if (status == CarStatus.SOLD) {
            return actions; // terminal: read-only
        }
        if (perms.contains(Perm.CARS_WRITE)) {
            actions.add(EDIT);
            actions.add(MOVE);
            if (status != CarStatus.RESERVED) {
                MANUAL_CAR_STATUSES.stream()
                        .filter(s -> s != status)
                        .forEach(s -> actions.add(AllowedActionsService.changeStatus(s)));
            }
        } else if (recordAccess.canWrite("CAR", car.getId())) {
            actions.add(EDIT);
        }
        if (perms.contains(Perm.CARS_DELETE) && status != CarStatus.RESERVED) {
            actions.add(DELETE);
        }
        if (perms.contains(Perm.RESERVATIONS_WRITE) && status == CarStatus.AVAILABLE) {
            actions.add(CREATE_RESERVATION);
        }
        if (perms.contains(Perm.INQUIRIES_WRITE)) {
            actions.add(CREATE_INQUIRY);
        }
        if (perms.contains(Perm.INSPECTIONS_CREATE)) {
            actions.add(CREATE_INSPECTION);
        }
        return actions;
    }

    @Override
    public List<String> forMotorcycle(MotorcycleResponse motorcycle) {
        Set<String> perms = currentPermissions();
        MotorcycleStatus status = motorcycle.getStatus();
        List<String> actions = new ArrayList<>();
        if (status == MotorcycleStatus.SOLD) {
            return actions;
        }
        if (perms.contains(Perm.MOTORCYCLES_WRITE)) {
            actions.add(EDIT);
            actions.add(MOVE);
            if (status != MotorcycleStatus.RESERVED) {
                MANUAL_MOTORCYCLE_STATUSES.stream()
                        .filter(s -> s != status)
                        .forEach(s -> actions.add(AllowedActionsService.changeStatus(s)));
            }
        }
        if (perms.contains(Perm.MOTORCYCLES_DELETE) && status != MotorcycleStatus.RESERVED) {
            actions.add(DELETE);
        }
        if (perms.contains(Perm.RESERVATIONS_WRITE) && status == MotorcycleStatus.AVAILABLE) {
            actions.add(CREATE_RESERVATION);
        }
        if (perms.contains(Perm.INQUIRIES_WRITE)) {
            actions.add(CREATE_INQUIRY);
        }
        if (perms.contains(Perm.INSPECTIONS_CREATE)) {
            actions.add(CREATE_INSPECTION);
        }
        return actions;
    }

    // ── Inquiries ────────────────────────────────────────────────────────────

    @Override
    public List<String> forInquiry(InquiryResponse inquiry) {
        Set<String> perms = currentPermissions();
        InquiryStatus status = inquiry.getStatus();
        List<String> actions = new ArrayList<>();
        boolean writer = perms.contains(Perm.INQUIRIES_WRITE);

        if (status != InquiryStatus.CLOSED && (writer || recordAccess.canWrite("INQUIRY", inquiry.getId()))) {
            actions.add(EDIT);
        }
        if (perms.contains(Perm.INQUIRIES_ASSIGN) && status != InquiryStatus.CLOSED) {
            actions.add(ASSIGN);
        }
        if (writer && status != null) {
            boolean hasResponse = inquiry.getResponse() != null && !inquiry.getResponse().isBlank();
            INQUIRY_TRANSITIONS.getOrDefault(status, Set.of()).stream()
                    // BL 9.3: RESPONDED requires response text
                    .filter(target -> target != InquiryStatus.RESPONDED || hasResponse)
                    .sorted()
                    .forEach(target -> actions.add(AllowedActionsService.changeStatus(target)));
        }
        if (perms.contains(Perm.INQUIRIES_CONVERT)
                && (status == InquiryStatus.OPEN || status == InquiryStatus.IN_PROGRESS)
                && inquiryVehicleAvailable(inquiry)) {
            actions.add(CONVERT_TO_RESERVATION);
        }
        if (perms.contains(Perm.LEAD_SCORING_READ)) {
            actions.add(SCORE_LEAD);
        }
        if (perms.contains(Perm.INQUIRIES_DELETE)) {
            actions.add(DELETE);
        }
        return actions;
    }

    private boolean inquiryVehicleAvailable(InquiryResponse inquiry) {
        if (inquiry.getCarId() != null) {
            return carRepository.findById(inquiry.getCarId())
                    .map(Car::getStatus)
                    .filter(s -> s == CarStatus.AVAILABLE)
                    .isPresent();
        }
        if (inquiry.getMotorcycleId() != null) {
            return motorcycleRepository.findById(inquiry.getMotorcycleId())
                    .map(Motorcycle::getStatus)
                    .filter(s -> s == MotorcycleStatus.AVAILABLE)
                    .isPresent();
        }
        return false;
    }

    // ── Reservations ─────────────────────────────────────────────────────────

    @Override
    public List<String> forReservation(ReservationResponse reservation) {
        Set<String> perms = currentPermissions();
        ReservationStatus status = reservation.getStatus();
        boolean active = status == ReservationStatus.PENDING || status == ReservationStatus.CONFIRMED;
        boolean depositPaid = Boolean.TRUE.equals(reservation.getDepositPaid());
        List<String> actions = new ArrayList<>();

        if (active && perms.contains(Perm.RESERVATIONS_WRITE)) {
            actions.add(EDIT);
            actions.add(CANCEL);
        } else if (active && recordAccess.canWrite("RESERVATION", reservation.getId())) {
            actions.add(EDIT);
        }
        if (active && perms.contains(Perm.RESERVATIONS_DEPOSIT)) {
            actions.add(depositPaid ? MARK_DEPOSIT_UNPAID : MARK_DEPOSIT_PAID);
        }
        // BL 10.5: only CONFIRMED reservations with the deposit paid can become a sale
        if (status == ReservationStatus.CONFIRMED && depositPaid && perms.contains(Perm.RESERVATIONS_CONVERT)) {
            actions.add(CONVERT_TO_SALE);
        }
        return actions;
    }

    // ── Tasks ────────────────────────────────────────────────────────────────

    @Override
    public List<String> forTask(TaskResponse task) {
        Set<String> perms = currentPermissions();
        Long currentId = CurrentEmployee.get().map(EmployeeUserDetails::getId).orElse(null);
        boolean manager = perms.contains(Perm.TASKS_ASSIGN); // task managers: may assign and move to any status
        boolean assignee = currentId != null && Objects.equals(currentId, task.getAssigneeId());
        TaskStatus status = task.getStatus();
        List<String> actions = new ArrayList<>();

        if (perms.contains(Perm.TASKS_WRITE) && (manager || assignee)) {
            actions.add(EDIT);
        }
        if (status != null && perms.contains(Perm.TASKS_WRITE)) {
            Set<TaskStatus> targets = TaskTransitions.allowedTargets(status, manager, assignee); // BL 13.2
            targets.stream().sorted()
                    .forEach(target -> actions.add(AllowedActionsService.changeStatus(target)));
        }
        if (manager) {
            actions.add(ASSIGN);
        }
        if (perms.contains(Perm.TASKS_DELETE) && status != TaskStatus.DONE) { // BL 13.4: DONE tasks cannot be deleted
            actions.add(DELETE);
        }
        return actions;
    }

    // ── Clients, sales, financial transactions ───────────────────────────────

    @Override
    public List<String> forClient(ClientResponse client) {
        return editIf(Perm.CLIENTS_WRITE, "CLIENT", client.getId());
    }

    @Override
    public List<String> forSale(SaleResponse sale) {
        return editIf(Perm.SALES_UPDATE, "SALE", sale.getId());
    }

    @Override
    public List<String> forTransaction(FinancialTransactionResponse transaction) {
        if (transaction.getTransactionType() == TransactionType.SALE) {
            return List.of(); // created by a sale: changes only with it
        }
        return editIf(Perm.TRANSACTIONS_UPDATE, "TRANSACTION", transaction.getId());
    }

    private List<String> editIf(String permission, String resourceType, Long id) {
        return currentPermissions().contains(permission) || recordAccess.canWrite(resourceType, id)
                ? List.of(EDIT) : List.of();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** Permission codes (and ROLE_ authorities) of the current employee; empty when unauthenticated. */
    private static Set<String> currentPermissions() {
        return CurrentEmployee.get()
                .map(p -> p.getAuthorities().stream()
                        .map(a -> a.getAuthority())
                        .collect(Collectors.toSet()))
                .orElseGet(Set::of);
    }
}
