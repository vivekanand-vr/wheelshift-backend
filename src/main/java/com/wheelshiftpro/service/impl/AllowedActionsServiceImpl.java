package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.InquiryResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AllowedActionsService;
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

import static com.wheelshiftpro.enums.rbac.RoleType.ADMIN;
import static com.wheelshiftpro.enums.rbac.RoleType.FINANCE;
import static com.wheelshiftpro.enums.rbac.RoleType.INSPECTOR;
import static com.wheelshiftpro.enums.rbac.RoleType.SALES;
import static com.wheelshiftpro.enums.rbac.RoleType.STORE_MANAGER;
import static com.wheelshiftpro.enums.rbac.RoleType.SUPER_ADMIN;

/**
 * Role sets mirror the {@code @PreAuthorize} rules of the corresponding write endpoints; state
 * rules mirror BUSINESS_LOGIC.md and the service-layer validations.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllowedActionsServiceImpl implements AllowedActionsService {

    private static final Set<RoleType> INVENTORY_WRITERS = EnumSet.of(SUPER_ADMIN, ADMIN, STORE_MANAGER);
    private static final Set<RoleType> ADMINS = EnumSet.of(SUPER_ADMIN, ADMIN);
    private static final Set<RoleType> SALES_TEAM = EnumSet.of(SUPER_ADMIN, ADMIN, SALES);
    private static final Set<RoleType> INSPECTION_CREATORS = EnumSet.of(SUPER_ADMIN, ADMIN, INSPECTOR, STORE_MANAGER);
    private static final Set<RoleType> LEAD_SCORERS = EnumSet.of(SUPER_ADMIN, ADMIN, SALES, STORE_MANAGER);
    private static final Set<RoleType> DEPOSIT_UPDATERS = EnumSet.of(SUPER_ADMIN, ADMIN, SALES, FINANCE);
    private static final Set<RoleType> TASK_MANAGERS = EnumSet.of(SUPER_ADMIN, ADMIN, STORE_MANAGER);

    /** Manual car status changes (BL: RESERVED/SOLD only via reservation and sale workflows). */
    private static final Set<CarStatus> MANUAL_CAR_STATUSES = EnumSet.of(CarStatus.AVAILABLE, CarStatus.MAINTENANCE);

    /** Manual motorcycle status changes (RESERVED/SOLD only via workflows). */
    private static final Set<MotorcycleStatus> MANUAL_MOTORCYCLE_STATUSES =
            EnumSet.complementOf(EnumSet.of(MotorcycleStatus.RESERVED, MotorcycleStatus.SOLD));

    /** BL 9.3 — mirrors InquiryServiceImpl#validateInquiryStatusTransition. */
    private static final Map<InquiryStatus, Set<InquiryStatus>> INQUIRY_TRANSITIONS = Map.of(
            InquiryStatus.OPEN, EnumSet.of(InquiryStatus.IN_PROGRESS, InquiryStatus.CLOSED),
            InquiryStatus.IN_PROGRESS, EnumSet.of(InquiryStatus.RESPONDED, InquiryStatus.CLOSED),
            InquiryStatus.RESPONDED, EnumSet.of(InquiryStatus.CLOSED),
            InquiryStatus.CLOSED, EnumSet.noneOf(InquiryStatus.class));

    /** BL 13.2 — transitions an assignee (non-manager) may make on their own task. */
    private static final Map<TaskStatus, Set<TaskStatus>> ASSIGNEE_TASK_TRANSITIONS = Map.of(
            TaskStatus.TODO, EnumSet.of(TaskStatus.IN_PROGRESS),
            TaskStatus.IN_PROGRESS, EnumSet.of(TaskStatus.REVIEW),
            TaskStatus.REVIEW, EnumSet.noneOf(TaskStatus.class),
            TaskStatus.DONE, EnumSet.noneOf(TaskStatus.class));

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;

    // ── Vehicles ─────────────────────────────────────────────────────────────

    @Override
    public List<String> forCar(CarResponse car) {
        Set<RoleType> roles = currentRoles();
        CarStatus status = car.getStatus();
        List<String> actions = new ArrayList<>();
        if (status == CarStatus.SOLD) {
            return actions; // terminal: read-only
        }
        if (hasAny(roles, INVENTORY_WRITERS)) {
            actions.add(EDIT);
            actions.add(MOVE);
            if (status != CarStatus.RESERVED) {
                MANUAL_CAR_STATUSES.stream()
                        .filter(s -> s != status)
                        .forEach(s -> actions.add(AllowedActionsService.changeStatus(s)));
            }
        }
        if (hasAny(roles, ADMINS) && status != CarStatus.RESERVED) {
            actions.add(DELETE);
        }
        if (hasAny(roles, SALES_TEAM)) {
            if (status == CarStatus.AVAILABLE) {
                actions.add(CREATE_RESERVATION);
            }
            actions.add(CREATE_INQUIRY);
        }
        if (hasAny(roles, INSPECTION_CREATORS)) {
            actions.add(CREATE_INSPECTION);
        }
        return actions;
    }

    @Override
    public List<String> forMotorcycle(MotorcycleResponse motorcycle) {
        Set<RoleType> roles = currentRoles();
        MotorcycleStatus status = motorcycle.getStatus();
        List<String> actions = new ArrayList<>();
        if (status == MotorcycleStatus.SOLD) {
            return actions;
        }
        if (hasAny(roles, INVENTORY_WRITERS)) {
            actions.add(EDIT);
            actions.add(MOVE);
            if (status != MotorcycleStatus.RESERVED) {
                MANUAL_MOTORCYCLE_STATUSES.stream()
                        .filter(s -> s != status)
                        .forEach(s -> actions.add(AllowedActionsService.changeStatus(s)));
            }
        }
        if (hasAny(roles, ADMINS) && status != MotorcycleStatus.RESERVED) {
            actions.add(DELETE);
        }
        if (hasAny(roles, SALES_TEAM)) {
            if (status == MotorcycleStatus.AVAILABLE) {
                actions.add(CREATE_RESERVATION);
            }
            actions.add(CREATE_INQUIRY);
        }
        if (hasAny(roles, INSPECTION_CREATORS)) {
            actions.add(CREATE_INSPECTION);
        }
        return actions;
    }

    // ── Inquiries ────────────────────────────────────────────────────────────

    @Override
    public List<String> forInquiry(InquiryResponse inquiry) {
        Set<RoleType> roles = currentRoles();
        InquiryStatus status = inquiry.getStatus();
        List<String> actions = new ArrayList<>();
        boolean salesTeam = hasAny(roles, SALES_TEAM);

        if (salesTeam && status != InquiryStatus.CLOSED) {
            actions.add(EDIT);
            actions.add(ASSIGN);
        }
        if (salesTeam && status != null) {
            boolean hasResponse = inquiry.getResponse() != null && !inquiry.getResponse().isBlank();
            INQUIRY_TRANSITIONS.getOrDefault(status, Set.of()).stream()
                    // BL 9.3: RESPONDED requires response text
                    .filter(target -> target != InquiryStatus.RESPONDED || hasResponse)
                    .sorted()
                    .forEach(target -> actions.add(AllowedActionsService.changeStatus(target)));
        }
        if (salesTeam
                && (status == InquiryStatus.OPEN || status == InquiryStatus.IN_PROGRESS)
                && inquiryVehicleAvailable(inquiry)) {
            actions.add(CONVERT_TO_RESERVATION);
        }
        if (hasAny(roles, LEAD_SCORERS)) {
            actions.add(SCORE_LEAD);
        }
        if (hasAny(roles, ADMINS)) {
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
        Set<RoleType> roles = currentRoles();
        ReservationStatus status = reservation.getStatus();
        boolean active = status == ReservationStatus.PENDING || status == ReservationStatus.CONFIRMED;
        boolean depositPaid = Boolean.TRUE.equals(reservation.getDepositPaid());
        List<String> actions = new ArrayList<>();

        if (active && hasAny(roles, SALES_TEAM)) {
            actions.add(EDIT);
            actions.add(CANCEL);
        }
        if (active && hasAny(roles, DEPOSIT_UPDATERS)) {
            actions.add(depositPaid ? MARK_DEPOSIT_UNPAID : MARK_DEPOSIT_PAID);
        }
        // BL 10.5: only CONFIRMED reservations with the deposit paid can become a sale
        if (status == ReservationStatus.CONFIRMED && depositPaid && hasAny(roles, SALES_TEAM)) {
            actions.add(CONVERT_TO_SALE);
        }
        return actions;
    }

    // ── Tasks ────────────────────────────────────────────────────────────────

    @Override
    public List<String> forTask(TaskResponse task) {
        Set<RoleType> roles = currentRoles();
        Long currentId = CurrentEmployee.get().map(EmployeeUserDetails::getId).orElse(null);
        boolean manager = hasAny(roles, TASK_MANAGERS);
        boolean assignee = currentId != null && Objects.equals(currentId, task.getAssigneeId());
        TaskStatus status = task.getStatus();
        List<String> actions = new ArrayList<>();

        if (manager || assignee) {
            actions.add(EDIT);
        }
        if (status != null) {
            Set<TaskStatus> targets = manager
                    ? EnumSet.complementOf(EnumSet.of(status))                    // BL 13.2: managers may move to any status
                    : assignee ? ASSIGNEE_TASK_TRANSITIONS.getOrDefault(status, Set.of())
                               : Set.of();
            targets.stream().sorted()
                    .forEach(target -> actions.add(AllowedActionsService.changeStatus(target)));
        }
        if (manager) {
            actions.add(ASSIGN);
            if (status != TaskStatus.DONE) { // BL 13.4: DONE tasks cannot be deleted
                actions.add(DELETE);
            }
        }
        return actions;
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static Set<RoleType> currentRoles() {
        return CurrentEmployee.get()
                .map(p -> p.getAuthorities().stream()
                        .map(a -> a.getAuthority())
                        .filter(a -> a.startsWith("ROLE_"))
                        .map(a -> a.substring("ROLE_".length()))
                        .map(AllowedActionsServiceImpl::toRoleType)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(() -> EnumSet.noneOf(RoleType.class))))
                .orElseGet(() -> EnumSet.noneOf(RoleType.class));
    }

    private static RoleType toRoleType(String name) {
        try {
            return RoleType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null; // custom roles carry no built-in privileges
        }
    }

    private static boolean hasAny(Set<RoleType> roles, Set<RoleType> required) {
        return roles.stream().anyMatch(required::contains);
    }
}
