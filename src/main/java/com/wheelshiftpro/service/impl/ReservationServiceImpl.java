package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.enums.PaymentMethod;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.service.notifications.ActiveRecipients;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.PageResponse;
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
import com.wheelshiftpro.service.ReservationService;
import com.wheelshiftpro.service.SaleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.wheelshiftpro.utils.PageRequests;
import com.wheelshiftpro.utils.ScopeSpecifications;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class ReservationServiceImpl implements ReservationService {

    private final ReservationRepository reservationRepository;
    private static final List<ReservationStatus> ACTIVE_STATUSES =
            List.of(ReservationStatus.PENDING, ReservationStatus.CONFIRMED);

    private static final BigDecimal DEFAULT_COMMISSION_RATE = BigDecimal.valueOf(5.0);

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final ClientRepository clientRepository;
    private final EmployeeRepository employeeRepository;
    private final ReservationMapper reservationMapper;
    private final AuditService auditService;
    private final SaleService saleService;
    private final DataScopeFilter dataScopeFilter;
    private final NotificationEventHelper notificationEventHelper;

    @Override
    public ReservationResponse createReservation(ReservationRequest request) {
        log.debug("Creating reservation for car ID: {} / motorcycle ID: {}",
                request.getCarId(), request.getMotorcycleId());

        // Validate expiry date
        if (request.getExpiryDate() != null && request.getExpiryDate().isBefore(LocalDateTime.now())) {
            throw new BusinessException("Expiry date must be in the future", "INVALID_EXPIRY_DATE");
        }

        // Validate deposit amount
        if (request.getDepositAmount() != null && request.getDepositAmount().compareTo(java.math.BigDecimal.ZERO) < 0) {
            throw new BusinessException("Deposit amount cannot be negative", "INVALID_DEPOSIT_AMOUNT");
        }

        // Exactly one vehicle (car XOR motorcycle)
        boolean forMotorcycle = request.getMotorcycleId() != null;
        if (forMotorcycle && request.getCarId() != null) {
            throw new BusinessException("Provide either carId or motorcycleId, not both", "SINGLE_VEHICLE_REQUIRED");
        }
        if (!forMotorcycle && request.getCarId() == null) {
            throw new BusinessException("A carId or motorcycleId is required", "VEHICLE_REQUIRED");
        }

        Car car = null;
        Motorcycle motorcycle = null;
        if (forMotorcycle) {
            motorcycle = motorcycleRepository.findById(request.getMotorcycleId())
                    .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", request.getMotorcycleId()));
            if (motorcycle.getStatus() != MotorcycleStatus.AVAILABLE) {
                throw new BusinessException("Motorcycle is not available for reservation. Current status: "
                        + motorcycle.getStatus(), "MOTORCYCLE_NOT_AVAILABLE");
            }
        } else {
            car = carRepository.findById(request.getCarId())
                    .orElseThrow(() -> new ResourceNotFoundException("Car", "id", request.getCarId()));
            if (car.getStatus() != CarStatus.AVAILABLE) {
                throw new BusinessException("Car is not available for reservation. Current status: " + car.getStatus(),
                        "CAR_NOT_AVAILABLE");
            }
        }

        Client client = clientRepository.findById(request.getClientId())
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", request.getClientId()));

        // Check for an existing active reservation
        if (forMotorcycle) {
            if (reservationRepository.existsByMotorcycleIdAndStatusIn(motorcycle.getId(), ACTIVE_STATUSES)) {
                throw new BusinessException("Motorcycle already has an active reservation", "RESERVATION_EXISTS");
            }
        } else if (reservationRepository.existsByCarIdAndStatusIn(request.getCarId(), ACTIVE_STATUSES)) {
            throw new BusinessException("Car already has an active reservation", "RESERVATION_EXISTS");
        }

        // A scoped employee may only reserve vehicles and clients within their scope
        Car scopedCar = car;
        Motorcycle scopedMotorcycle = motorcycle;
        dataScopeFilter.check(scope -> scope.allowsVehicle(scopedCar, scopedMotorcycle)
                && clientRepository.exists(idIs(Client.class, client.getId()).and(ScopeSpecifications.clients(scope))),
                null, null);

        Reservation reservation = reservationMapper.toEntity(request);
        reservation.setClient(client);
        reservation.setStatus(ReservationStatus.CONFIRMED);

        String vehicleLabel;
        if (forMotorcycle) {
            reservation.setMotorcycle(motorcycle);
            reservation.setVehicleType(VehicleType.MOTORCYCLE);
            motorcycle.setStatus(MotorcycleStatus.RESERVED);
            motorcycleRepository.save(motorcycle);
            vehicleLabel = "Motorcycle ID: " + motorcycle.getId();
        } else {
            reservation.setCar(car);
            reservation.setVehicleType(VehicleType.CAR);
            car.setStatus(CarStatus.RESERVED);
            carRepository.save(car);
            vehicleLabel = "Car ID: " + car.getId();
        }

        Reservation saved = reservationRepository.save(reservation);

        auditService.log(AuditCategory.RESERVATION, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), vehicleLabel + ", Client: " + client.getName());
        notifyStoreManagers(saved, NotificationEventType.RESERVATION_CREATED, vehicleLabel);

        log.info("Created reservation with ID: {}", saved.getId());
        return reservationMapper.toResponse(saved);
    }

    @Override
    public ReservationResponse updateReservation(Long id, ReservationRequest request) {
        log.debug("Updating reservation ID: {}", id);

        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", "id", id));
        assertReservationInScope(reservation);

        assertNoWorkflowFieldChange(reservation, request);
        validateUpdatedDates(reservation, request);

        // status and depositPaid are ignored by the mapper: they change only through their own endpoints
        LocalDateTime previousExpiry = reservation.getExpiryDate();
        reservationMapper.updateEntityFromRequest(request, reservation);
        if (!java.util.Objects.equals(previousExpiry, reservation.getExpiryDate())) {
            reservation.setExpiryReminderSentAt(null); // the new expiry gets its own reminder
        }
        Reservation updated = reservationRepository.save(reservation);

        auditService.log(AuditCategory.RESERVATION, id, "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Reservation updated");

        log.info("Updated reservation ID: {}", id);
        return reservationMapper.toResponse(updated);
    }

    /**
     * 409 {@code STATUS_NOT_EDITABLE} when the general edit tries to change the status or the deposit flag. Those
     * have side effects (vehicle release, sale conversion, audit) and change only through {@code /cancel},
     * {@code /convert-to-sale}, the expiry job and {@code /deposit-status}. Echoing the current values is allowed,
     * so clients that send the whole record back keep working.
     */
    private static void assertNoWorkflowFieldChange(Reservation reservation, ReservationRequest request) {
        if (request.getStatus() != null && request.getStatus() != reservation.getStatus()) {
            throw new BusinessException("The reservation status cannot be edited; use the cancel or "
                    + "convert-to-sale endpoints instead", "STATUS_NOT_EDITABLE");
        }
        if (request.getDepositPaid() != null && !request.getDepositPaid().equals(reservation.getDepositPaid())) {
            throw new BusinessException("The deposit status cannot be edited here; use PUT /reservations/{id}/deposit-status",
                    "STATUS_NOT_EDITABLE");
        }
    }

    /**
     * A changed expiry date must be in the future and after the reservation date, and only an active reservation
     * may have its dates moved (a cancelled, expired or fulfilled one is history).
     */
    private static void validateUpdatedDates(Reservation reservation, ReservationRequest request) {
        LocalDateTime newExpiry = request.getExpiryDate();
        LocalDateTime newReservationDate = request.getReservationDate();
        boolean expiryChanged = newExpiry != null && !newExpiry.equals(reservation.getExpiryDate());
        boolean reservationDateChanged = newReservationDate != null
                && !newReservationDate.equals(reservation.getReservationDate());
        if (!expiryChanged && !reservationDateChanged) {
            return;
        }
        if (!reservation.getStatus().isActive()) {
            throw new BusinessException("Only a pending or confirmed reservation can have its dates changed",
                    "INVALID_RESERVATION_STATUS");
        }
        LocalDateTime expiry = newExpiry != null ? newExpiry : reservation.getExpiryDate();
        LocalDateTime reservedAt = newReservationDate != null ? newReservationDate : reservation.getReservationDate();
        if (expiryChanged && !expiry.isAfter(LocalDateTime.now())) {
            throw new BusinessException("Expiry date must be in the future", "INVALID_EXPIRY_DATE");
        }
        if (expiry != null && reservedAt != null && !expiry.isAfter(reservedAt)) {
            throw new BusinessException("Expiry date must be after the reservation date", "INVALID_EXPIRY_DATE");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationResponse getReservationById(Long id) {
        log.debug("Fetching reservation ID: {}", id);

        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", "id", id));
        assertReservationInScope(reservation);

        return reservationMapper.toResponse(reservation);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getAllReservations(int page, int size) {
        log.debug("Fetching all reservations - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("reservationDate").descending());
        Page<Reservation> reservationsPage = page(ScopeSpecifications.all(), pageable, () -> reservationRepository.findAll(pageable));

        return buildPageResponse(reservationsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getReservationsByStatus(ReservationStatus status, int page, int size) {
        log.debug("Fetching reservations by status: {}", status);

        Pageable pageable = PageRequests.of(page, size, Sort.by("reservationDate").descending());
        Page<Reservation> reservationsPage = page(statusIs(status), pageable, () -> reservationRepository.findByStatus(status, pageable));

        return buildPageResponse(reservationsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getReservationsByClient(Long clientId, int page, int size) {
        log.debug("Fetching reservations for client ID: {}", clientId);

        if (!clientRepository.existsById(clientId)) {
            throw new ResourceNotFoundException("Client", "id", clientId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("reservationDate").descending());
        Page<Reservation> reservationsPage = page((r, q, cb) -> cb.equal(r.get("client").get("id"), clientId), pageable,
                () -> reservationRepository.findByClientId(clientId, pageable));

        return buildPageResponse(reservationsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getActiveReservations(int page, int size) {
        log.debug("Fetching active reservations");

        Pageable pageable = PageRequests.of(page, size, Sort.by("reservationDate").descending());
        Page<Reservation> reservationsPage = page(statusIs(ReservationStatus.CONFIRMED), pageable,
                () -> reservationRepository.findByStatus(ReservationStatus.CONFIRMED, pageable));

        return buildPageResponse(reservationsPage);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> getExpiringReservations(int daysUntilExpiry, int page, int size) {
        log.debug("Fetching reservations expiring in {} days", daysUntilExpiry);

        LocalDateTime startTime = LocalDateTime.now();
        LocalDateTime endTime = startTime.plusDays(daysUntilExpiry);
        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        Pageable pageable = PageRequests.of(page, size, Sort.by("expiryDate"));
        Specification<Reservation> expiring = statusIs(ReservationStatus.CONFIRMED)
                .and((r, q, cb) -> cb.between(r.get("expiryDate"), startTime, endTime));
        Page<Reservation> reservationsPage = reservationRepository.findAll(
                scope.map(s -> expiring.and(scopeSpec(s))).orElse(expiring), pageable);

        return buildPageResponse(reservationsPage);
    }

    @Override
    public SaleResponse convertToSale(Long reservationId, Long employeeId) {
        return convertToSale(reservationId, employeeId, null, null, null);
    }

    @Override
    public SaleResponse convertToSale(Long reservationId, Long employeeId, BigDecimal agreedPrice,
                                      BigDecimal commissionRate, PaymentMethod paymentMethod) {
        log.debug("Converting reservation ID: {} to sale", reservationId);

        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", "id", reservationId));
        assertReservationInScope(reservation);

        if (reservation.getStatus() != ReservationStatus.CONFIRMED) {
            throw new BusinessException("Only confirmed reservations can be converted to sales", "INVALID_RESERVATION_STATUS");
        }

        if (!reservation.getDepositPaid()) {
            throw new BusinessException("Deposit must be paid before converting to sale", "DEPOSIT_NOT_PAID");
        }

        Employee seller = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        if (seller.getStatus() != com.wheelshiftpro.enums.EmployeeStatus.ACTIVE) {
            throw new BusinessException("Sales can only be recorded for an active employee", "EMPLOYEE_NOT_ACTIVE");
        }

        // Determine vehicle details
        Car car = reservation.getCar();
        Motorcycle motorcycle = reservation.getMotorcycle();
        BigDecimal salePrice;
        Long vehicleId;

        if (reservation.getVehicleType() == VehicleType.CAR && car != null) {
            vehicleId = car.getId();
            salePrice = car.getSellingPrice();
        } else if (reservation.getVehicleType() == VehicleType.MOTORCYCLE && motorcycle != null) {
            vehicleId = motorcycle.getId();
            salePrice = motorcycle.getSellingPrice();
        } else {
            throw new BusinessException("Reservation has no valid vehicle associated", "NO_VEHICLE");
        }
        if (agreedPrice != null) {
            salePrice = agreedPrice; // the negotiated price; the listed selling price is only the default
        }

        // Build SaleRequest from reservation
        SaleRequest saleRequest = SaleRequest.builder()
                .carId(reservation.getVehicleType() == VehicleType.CAR ? car.getId() : null)
                .motorcycleId(reservation.getVehicleType() == VehicleType.MOTORCYCLE ? motorcycle.getId() : null)
                .clientId(reservation.getClient().getId())
                .employeeId(employeeId)
                .saleDate(LocalDateTime.now())
                .salePrice(salePrice)
                .commissionRate(commissionRate != null ? commissionRate : DEFAULT_COMMISSION_RATE)
                .paymentMethod(paymentMethod)
                .build();

        // Create the sale (all sale creation side effects handled by SaleService)
        SaleResponse saleResponse = saleService.createSale(saleRequest);

        // The sale consumed the reservation (createSale already fulfils the vehicle's active reservations)
        reservation.setStatus(ReservationStatus.FULFILLED);
        reservationRepository.save(reservation);

        auditService.log(AuditCategory.RESERVATION, reservationId, "CONVERT_TO_SALE", AuditLevel.CRITICAL,
                resolveCurrentEmployee(), 
                "Converted to sale ID: " + saleResponse.getId() + ", Vehicle ID: " + vehicleId + ", Price: " + salePrice);

        log.info("Converted reservation ID: {} to sale ID: {}", reservationId, saleResponse.getId());
        return saleResponse;
    }

    @Override
    public ReservationResponse cancelReservation(Long reservationId) {
        log.debug("Cancelling reservation ID: {}", reservationId);

        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", "id", reservationId));
        assertReservationInScope(reservation);

        assertNotFulfilled(reservation);
        if (!reservation.getStatus().isActive()) {
            throw new BusinessException("Only confirmed or pending reservations can be cancelled", "INVALID_RESERVATION_STATUS");
        }

        reservation.setStatus(ReservationStatus.CANCELLED);

        // Revert vehicle status
        releaseVehicle(reservation);

        Reservation updated = reservationRepository.save(reservation);

        auditService.log(AuditCategory.RESERVATION, reservationId, "STATUS_CHANGE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "Reservation cancelled");
        notifyStoreManagers(updated, NotificationEventType.RESERVATION_CANCELLED, vehicleLabel(updated));

        log.info("Cancelled reservation ID: {}", reservationId);
        return reservationMapper.toResponse(updated);
    }

    @Override
    public void expireReservations() {
        log.debug("Expiring past-due reservations");

        LocalDateTime now = LocalDateTime.now();
        List<Reservation> expiredReservations = reservationRepository.findExpiredReservations(now);

        for (Reservation reservation : expiredReservations) {
            reservation.setStatus(ReservationStatus.EXPIRED);

            // Revert vehicle status (only if it is still held by this reservation)
            releaseVehicle(reservation);

            reservationRepository.save(reservation);

            auditService.log(AuditCategory.RESERVATION, reservation.getId(), "STATUS_CHANGE", AuditLevel.HIGH,
                    null, "Reservation expired (automated)");
            notifyStoreManagers(reservation, NotificationEventType.RESERVATION_EXPIRED, vehicleLabel(reservation));
        }

        log.info("Expired {} reservations", expiredReservations.size());
    }

    @Override
    public void sendExpiryReminders() {
        LocalDateTime now = LocalDateTime.now();
        List<Reservation> due = reservationRepository.findDueForExpiryReminder(now, now.plusHours(24));
        for (Reservation reservation : due) {
            reservation.setExpiryReminderSentAt(now);
            reservationRepository.save(reservation);
            long hours = Math.max(0, java.time.Duration.between(now, reservation.getExpiryDate()).toHours());
            notifyStoreManagers(reservation, NotificationEventType.RESERVATION_EXPIRING, vehicleLabel(reservation),
                    java.util.Map.of("hoursRemaining", hours));
        }
        if (!due.isEmpty()) {
            log.info("Sent expiry reminders for {} reservation(s)", due.size());
        }
    }

    /** BL 10.x side effects: reservation events go to the active store managers, after commit. */
    private void notifyStoreManagers(Reservation reservation, NotificationEventType type, String vehicleLabel) {
        notifyStoreManagers(reservation, type, vehicleLabel, java.util.Map.of());
    }

    private void notifyStoreManagers(Reservation reservation, NotificationEventType type, String vehicleLabel,
                                     java.util.Map<String, Object> extra) {
        java.util.Map<String, Object> data = new java.util.HashMap<>(extra);
        data.put("reservationId", reservation.getId());
        data.put("carModel", vehicleLabel);
        data.put("clientName", reservation.getClient() != null ? reservation.getClient().getName() : "");
        data.put("pickupDate", reservation.getReservationDate() != null ? reservation.getReservationDate().toString() : "");
        data.put("expiryDate", reservation.getExpiryDate() != null ? reservation.getExpiryDate().toString() : "");
        notificationEventHelper.notifyAfterCommit(
                ActiveRecipients.idsWithRoles(employeeRepository, RoleType.STORE_MANAGER),
                type, "Reservation", reservation.getId(), data);
    }

    private static String vehicleLabel(Reservation reservation) {
        if (reservation.getMotorcycle() != null) {
            return "Motorcycle ID: " + reservation.getMotorcycle().getId();
        }
        return reservation.getCar() != null ? "Car ID: " + reservation.getCar().getId() : "";
    }

    @Override
    public ReservationResponse updateDepositStatus(Long reservationId, boolean depositPaid) {
        log.debug("Updating deposit status for reservation ID: {}", reservationId);

        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", "id", reservationId));
        assertReservationInScope(reservation);

        reservation.setDepositPaid(depositPaid);
        Reservation updated = reservationRepository.save(reservation);

        auditService.log(AuditCategory.RESERVATION, reservationId, "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Deposit status: " + depositPaid);

        log.info("Updated deposit status for reservation ID: {}", reservationId);
        return reservationMapper.toResponse(updated);
    }

    /**
     * 409 {@code RESERVATION_FULFILLED} when a sale has consumed the reservation: cancelling it would undo part of
     * a sale.
     */
    private static void assertNotFulfilled(Reservation reservation) {
        if (reservation.getStatus() == ReservationStatus.FULFILLED) {
            throw new BusinessException("The reservation was fulfilled by a sale; delete the sale instead",
                    "RESERVATION_FULFILLED");
        }
    }

    /**
     * Puts the reserved vehicle (car or motorcycle) back to AVAILABLE, but only while it is still RESERVED: a
     * vehicle that was sold, or moved to maintenance, meanwhile is never touched.
     */
    private void releaseVehicle(Reservation reservation) {
        if (reservation.getMotorcycle() != null) {
            Motorcycle motorcycle = reservation.getMotorcycle();
            if (motorcycle.getStatus() == MotorcycleStatus.RESERVED) {
                motorcycle.setStatus(MotorcycleStatus.AVAILABLE);
                motorcycleRepository.save(motorcycle);
            }
        } else if (reservation.getCar() != null) {
            Car car = reservation.getCar();
            if (car.getStatus() == CarStatus.RESERVED) {
                car.setStatus(CarStatus.AVAILABLE);
                carRepository.save(car);
            }
        }
    }

    private PageResponse<ReservationResponse> buildPageResponse(Page<Reservation> page) {
        List<ReservationResponse> content = reservationMapper.toResponseList(page.getContent());

        return PageResponse.<ReservationResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
    // ---- data scope ----

    /** Reservations follow the vehicle's location, and the client under ASSIGNMENT / DEPARTMENT scope. */
    public static Specification<Reservation> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.<Reservation>vehicleLocation(scope, "car", "motorcycle")
                .and(ScopeSpecifications.clientRelation(scope, root -> root.get("client").get("id")));
    }

    private void assertReservationInScope(Reservation reservation) {
        dataScopeFilter.check(scope -> reservationRepository.exists(
                idIs(Reservation.class, reservation.getId()).and(scopeSpec(scope))),
                ResourceType.RESERVATION, reservation.getId());
    }

    private Page<Reservation> page(Specification<Reservation> criteria, Pageable pageable,
                                   Supplier<Page<Reservation>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> reservationRepository.findAll(criteria.and(scopeSpec(scope)), pageable))
                .orElseGet(unrestricted);
    }

    private static Specification<Reservation> statusIs(ReservationStatus status) {
        return (r, q, cb) -> cb.equal(r.get("status"), status);
    }

    private static <T> Specification<T> idIs(Class<T> type, Long id) {
        return (r, q, cb) -> cb.equal(r.get("id"), id);
    }
}
