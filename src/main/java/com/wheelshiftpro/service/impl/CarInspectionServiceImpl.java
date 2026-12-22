package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.request.CarInspectionRequest;
import com.wheelshiftpro.dto.response.CarInspectionResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.CarInspection;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.CarInspectionMapper;
import com.wheelshiftpro.repository.CarInspectionRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.CarInspectionService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import org.springframework.data.jpa.domain.Specification;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class CarInspectionServiceImpl implements CarInspectionService {

    private final CarInspectionRepository carInspectionRepository;
    private final CarInspectionMapper carInspectionMapper;
    private final CarRepository carRepository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;
    private final com.wheelshiftpro.mapper.CarMapper carMapper;
    private final com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;

    @Override
    public CarInspectionResponse createInspection(CarInspectionRequest request) {
        log.debug("Creating inspection for car ID: {}", request.getCarId());

        if (!carRepository.existsById(request.getCarId())) {
            throw new ResourceNotFoundException("Car", "id", request.getCarId());
        }
        assertVehicleInScope(request.getCarId());

        if (request.getInspectionDate().isAfter(LocalDate.now())) {
            throw new BusinessException("Inspection date cannot be in the future", "FUTURE_INSPECTION_DATE");
        }

        CarInspection inspection = carInspectionMapper.toEntity(request);
        inspection.setCar(carRepository.getReferenceById(request.getCarId()));
        // The recording employee is the inspector; the free-text name defaults to theirs
        Employee inspector = currentEmployeeEntity();
        inspection.setInspector(inspector);
        if ((inspection.getInspectorName() == null || inspection.getInspectorName().isBlank()) && inspector != null) {
            inspection.setInspectorName(inspector.getName());
        }
        CarInspection saved = carInspectionRepository.save(inspection);

        auditService.log(AuditCategory.INSPECTION, saved.getId(), "CREATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(),
                "Car ID: " + request.getCarId() + ", Date: " + saved.getInspectionDate());
        if (Boolean.FALSE.equals(saved.getInspectionPass())) {
            notifyFailed(saved.getId(), "Car", request.getCarId());
        }
        log.info("Created inspection with ID: {}", saved.getId());
        return carInspectionMapper.toResponse(saved);
    }

    @Override
    public CarInspectionResponse updateInspection(Long id, CarInspectionRequest request) {
        log.debug("Updating inspection ID: {}", id);

        CarInspection inspection = carInspectionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CarInspection", "id", id));
        assertInScope(inspection);

        if (request.getInspectionDate() != null && request.getInspectionDate().isAfter(LocalDate.now())) {
            throw new BusinessException("Inspection date cannot be in the future", "FUTURE_INSPECTION_DATE");
        }

        boolean wasFailed = Boolean.FALSE.equals(inspection.getInspectionPass());
        carInspectionMapper.updateEntityFromRequest(request, inspection);
        CarInspection updated = carInspectionRepository.save(inspection);
        if (!wasFailed && Boolean.FALSE.equals(updated.getInspectionPass())) {
            notifyFailed(updated.getId(), "Car", updated.getCar() != null ? updated.getCar().getId() : null);
        }

        auditService.log(AuditCategory.INSPECTION, id, "UPDATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Car inspection updated");
        log.info("Updated inspection ID: {}", id);
        return carInspectionMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public CarInspectionResponse getInspectionById(Long id) {
        log.debug("Fetching inspection ID: {}", id);

        CarInspection inspection = carInspectionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CarInspection", "id", id));
        assertInScope(inspection);

        return carInspectionMapper.toResponse(inspection);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarInspectionResponse> getAllInspections(int page, int size) {
        log.debug("Fetching all inspections - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        Page<CarInspection> inspectionsPage = page(ScopeSpecifications.all(), pageable, () -> carInspectionRepository.findAll(pageable));

        return buildPageResponse(inspectionsPage);
    }

    @Override
    public void deleteInspection(Long id) {
        log.debug("Deleting inspection ID: {}", id);

        if (!carInspectionRepository.existsById(id)) {
            throw new ResourceNotFoundException("CarInspection", "id", id);
        }
        dataScopeFilter.check(scope -> carInspectionRepository.exists(
                ((Specification<CarInspection>) (r, q, cb) -> cb.equal(r.get("id"), id)).and(scopeSpec(scope))),
                null, null);

        carInspectionRepository.deleteById(id);
        auditService.log(AuditCategory.INSPECTION, id, "DELETE",
                AuditLevel.HIGH, resolveCurrentEmployee(), "Car inspection deleted");
        log.info("Deleted inspection ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarInspectionResponse> getInspectionsByCarId(Long carId, int page, int size) {
        log.debug("Fetching inspections for car ID: {}", carId);

        if (!carRepository.existsById(carId)) {
            throw new ResourceNotFoundException("Car", "id", carId);
        }
        assertVehicleInScope(carId);

        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        Page<CarInspection> inspectionsPage = carInspectionRepository.findByCarId(carId, pageable);

        return buildPageResponse(inspectionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public CarInspectionResponse getLatestInspectionByCarId(Long carId) {
        log.debug("Fetching latest inspection for car ID: {}", carId);

        if (!carRepository.existsById(carId)) {
            throw new ResourceNotFoundException("Car", "id", carId);
        }
        assertVehicleInScope(carId);

        CarInspection inspection = carInspectionRepository.findLatestByCarId(carId)
                .orElseThrow(() -> new ResourceNotFoundException("CarInspection", "carId", carId));

        return carInspectionMapper.toResponse(inspection);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarInspectionResponse> getInspectionsByEmployeeId(Long employeeId, int page, int size) {
        log.debug("Fetching inspections by employee ID: {}", employeeId);

        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        Specification<CarInspection> byInspector = (r, q, cb) -> cb.equal(r.get("inspector").get("id"), employeeId);
        Page<CarInspection> inspectionsPage = page(byInspector, pageable,
                () -> carInspectionRepository.findAll(byInspector, pageable));

        return buildPageResponse(inspectionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarInspectionResponse> getInspectionsByDateRange(LocalDate startDate, LocalDate endDate,
                                                                          int page, int size) {
        log.debug("Fetching inspections between {} and {}", startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        Specification<CarInspection> inRange =
                (r, q, cb) -> cb.between(r.get("inspectionDate"), startDate, endDate);
        Page<CarInspection> inspectionsPage = page(inRange, pageable,
                () -> carInspectionRepository.findByInspectionDateBetween(startDate, endDate, pageable));

        return buildPageResponse(inspectionsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarResponse> getCarsRequiringInspection(int daysSinceLastInspection, int page, int size) {
        log.debug("Fetching cars requiring inspection (last inspection > {} days ago)", daysSinceLastInspection);

        if (daysSinceLastInspection < 0) {
            throw new BusinessException("daysSinceLastInspection must not be negative", "INVALID_DAYS");
        }
        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").ascending());
        Specification<Car> spec = requiringInspection(LocalDate.now().minusDays(daysSinceLastInspection));
        Specification<Car> scoped = dataScopeFilter.restriction()
                .map(scope -> spec.and(ScopeSpecifications.<Car>vehicles(scope)))
                .orElse(spec);
        Page<Car> cars = carRepository.findAll(scoped, pageable);

        return PageResponse.<CarResponse>builder()
                .content(carMapper.toResponseList(cars.getContent()))
                .pageNumber(cars.getNumber())
                .pageSize(cars.getSize())
                .totalElements(cars.getTotalElements())
                .totalPages(cars.getTotalPages())
                .last(cars.isLast())
                .first(cars.isFirst())
                .build();
    }

    /**
     * Cars in stock (not SOLD) with no inspection on or after {@code cutoff}: never inspected, or last inspected
     * before it. Oldest stock first.
     */
    public static Specification<Car> requiringInspection(LocalDate cutoff) {
        return (root, query, cb) -> {
            var recent = query.subquery(Long.class);
            var inspection = recent.from(CarInspection.class);
            recent.select(inspection.<Long>get("id")).where(
                    cb.equal(inspection.get("car"), root),
                    cb.greaterThanOrEqualTo(inspection.get("inspectionDate"), cutoff));
            return cb.and(cb.notEqual(root.get("status"), com.wheelshiftpro.enums.CarStatus.SOLD),
                    cb.not(cb.exists(recent)));
        };
    }

    /** BL 4.x: {@code INSPECTION_FAILED} to the active store managers, after commit. */
    private void notifyFailed(Long inspectionId, String vehicleType, Long vehicleId) {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("inspectionId", inspectionId);
        data.put("vehicleType", vehicleType);
        data.put("vehicleId", vehicleId);
        notificationEventHelper.notifyAfterCommit(
                com.wheelshiftpro.service.notifications.ActiveRecipients.idsWithRoles(employeeRepository,
                        com.wheelshiftpro.enums.rbac.RoleType.STORE_MANAGER),
                com.wheelshiftpro.enums.notifications.NotificationEventType.INSPECTION_FAILED,
                "CarInspection", inspectionId, data);
    }

    private Employee currentEmployeeEntity() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.findById(u.getId()).orElse(null);
        }
        return null;
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    private PageResponse<CarInspectionResponse> buildPageResponse(Page<CarInspection> page) {
        List<CarInspectionResponse> content = carInspectionMapper.toResponseList(page.getContent());

        return PageResponse.<CarInspectionResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }
    // ---- data scope ----

    /** Inspections follow the inspected vehicle's storage location. */
    public static Specification<CarInspection> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.vehicleLocation(scope, "car", null);
    }

    private void assertInScope(CarInspection inspection) {
        dataScopeFilter.check(scope -> scope.allowsVehicle(inspection.getCar(), null), null, null);
    }

    private void assertVehicleInScope(Long vehicleId) {
        dataScopeFilter.check(scope -> carRepository.exists(
                ScopeSpecifications.<Car>vehicles(scope).and((r, q, cb) -> cb.equal(r.get("id"), vehicleId))),
                ResourceType.CAR, vehicleId);
    }

    private Page<CarInspection> page(Specification<CarInspection> criteria, Pageable pageable, Supplier<Page<CarInspection>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> carInspectionRepository.findAll(criteria.and(scopeSpec(scope)), pageable))
                .orElseGet(unrestricted);
    }
}
