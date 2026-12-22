package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.MotorcycleInspectionRequest;
import com.wheelshiftpro.dto.response.MotorcycleInspectionResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.MotorcycleInspectionMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.MotorcycleInspectionRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.MotorcycleInspectionService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.wheelshiftpro.entity.Motorcycle;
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
public class MotorcycleInspectionServiceImpl implements MotorcycleInspectionService {

    private final MotorcycleInspectionRepository motorcycleInspectionRepository;
    private final MotorcycleInspectionMapper motorcycleInspectionMapper;
    private final MotorcycleRepository motorcycleRepository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;
    private final com.wheelshiftpro.service.notifications.NotificationEventHelper notificationEventHelper;

    @Override
    public MotorcycleInspectionResponse createInspection(MotorcycleInspectionRequest request) {
        log.debug("Creating inspection for motorcycle ID: {}", request.getMotorcycleId());

        if (!motorcycleRepository.existsById(request.getMotorcycleId())) {
            throw new ResourceNotFoundException("Motorcycle", "id", request.getMotorcycleId());
        }
        assertVehicleInScope(request.getMotorcycleId());

        if (request.getInspectorId() != null && !employeeRepository.existsById(request.getInspectorId())) {
            throw new ResourceNotFoundException("Employee", "id", request.getInspectorId());
        }

        if (request.getInspectionDate().isAfter(LocalDate.now())) {
            throw new BusinessException("Inspection date cannot be in the future", "FUTURE_INSPECTION_DATE");
        }

        MotorcycleInspection inspection = motorcycleInspectionMapper.toEntity(request);
        inspection.setMotorcycle(motorcycleRepository.getReferenceById(request.getMotorcycleId()));
        if (request.getInspectorId() != null) {
            inspection.setInspector(employeeRepository.getReferenceById(request.getInspectorId()));
        }
        MotorcycleInspection saved = motorcycleInspectionRepository.save(inspection);

        auditService.log(AuditCategory.INSPECTION, saved.getId(), "CREATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(),
                "Motorcycle ID: " + request.getMotorcycleId() + ", Date: " + saved.getInspectionDate());
        if (Boolean.FALSE.equals(saved.getPassed())) {
            notifyFailed(saved.getId(), request.getMotorcycleId());
        }
        log.info("Created motorcycle inspection with ID: {}", saved.getId());
        return motorcycleInspectionMapper.toResponse(saved);
    }

    @Override
    public MotorcycleInspectionResponse updateInspection(Long id, MotorcycleInspectionRequest request) {
        log.debug("Updating motorcycle inspection ID: {}", id);

        MotorcycleInspection inspection = motorcycleInspectionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("MotorcycleInspection", "id", id));
        assertInScope(inspection);

        if (request.getInspectionDate() != null && request.getInspectionDate().isAfter(LocalDate.now())) {
            throw new BusinessException("Inspection date cannot be in the future", "FUTURE_INSPECTION_DATE");
        }

        if (request.getInspectorId() != null && !employeeRepository.existsById(request.getInspectorId())) {
            throw new ResourceNotFoundException("Employee", "id", request.getInspectorId());
        }

        boolean wasFailed = Boolean.FALSE.equals(inspection.getPassed());
        motorcycleInspectionMapper.updateEntityFromRequest(request, inspection);
        if (request.getInspectorId() != null) {
            inspection.setInspector(employeeRepository.getReferenceById(request.getInspectorId()));
        }
        MotorcycleInspection updated = motorcycleInspectionRepository.save(inspection);
        if (!wasFailed && Boolean.FALSE.equals(updated.getPassed())) {
            notifyFailed(updated.getId(), updated.getMotorcycle() != null ? updated.getMotorcycle().getId() : null);
        }

        auditService.log(AuditCategory.INSPECTION, id, "UPDATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Motorcycle inspection updated");
        log.info("Updated motorcycle inspection ID: {}", id);
        return motorcycleInspectionMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public MotorcycleInspectionResponse getInspectionById(Long id) {
        log.debug("Fetching motorcycle inspection ID: {}", id);

        MotorcycleInspection inspection = motorcycleInspectionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("MotorcycleInspection", "id", id));
        assertInScope(inspection);

        return motorcycleInspectionMapper.toResponse(inspection);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getAllInspections(int page, int size) {
        log.debug("Fetching all motorcycle inspections - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        Page<MotorcycleInspection> inspectionsPage = page(ScopeSpecifications.all(), pageable, () -> motorcycleInspectionRepository.findAll(pageable));

        return buildPageResponse(inspectionsPage);
    }

    @Override
    public void deleteInspection(Long id) {
        log.debug("Deleting motorcycle inspection ID: {}", id);

        if (!motorcycleInspectionRepository.existsById(id)) {
            throw new ResourceNotFoundException("MotorcycleInspection", "id", id);
        }
        dataScopeFilter.check(scope -> motorcycleInspectionRepository.exists(
                ((Specification<MotorcycleInspection>) (r, q, cb) -> cb.equal(r.get("id"), id)).and(scopeSpec(scope))),
                null, null);

        motorcycleInspectionRepository.deleteById(id);
        auditService.log(AuditCategory.INSPECTION, id, "DELETE",
                AuditLevel.HIGH, resolveCurrentEmployee(), "Motorcycle inspection deleted");
        log.info("Deleted motorcycle inspection ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsByMotorcycleId(Long motorcycleId, int page, int size) {
        log.debug("Fetching inspections for motorcycle ID: {}", motorcycleId);

        if (!motorcycleRepository.existsById(motorcycleId)) {
            throw new ResourceNotFoundException("Motorcycle", "id", motorcycleId);
        }
        assertVehicleInScope(motorcycleId);

        return list(attributeEquals("motorcycle", motorcycleId), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public MotorcycleInspectionResponse getLatestInspectionByMotorcycleId(Long motorcycleId) {
        log.debug("Fetching latest inspection for motorcycle ID: {}", motorcycleId);

        if (!motorcycleRepository.existsById(motorcycleId)) {
            throw new ResourceNotFoundException("Motorcycle", "id", motorcycleId);
        }
        assertVehicleInScope(motorcycleId);

        MotorcycleInspection inspection = motorcycleInspectionRepository.findLatestInspectionForMotorcycle(motorcycleId)
                .orElseThrow(() -> new ResourceNotFoundException("MotorcycleInspection", "motorcycleId", motorcycleId));

        return motorcycleInspectionMapper.toResponse(inspection);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsByInspectorId(Long inspectorId, int page, int size) {
        log.debug("Fetching inspections by inspector ID: {}", inspectorId);

        if (!employeeRepository.existsById(inspectorId)) {
            throw new ResourceNotFoundException("Employee", "id", inspectorId);
        }

        return list(attributeEquals("inspector", inspectorId), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsByDateRange(LocalDate startDate, LocalDate endDate,
                                                                                 int page, int size) {
        log.debug("Fetching motorcycle inspections between {} and {}", startDate, endDate);

        return list((r, q, cb) -> cb.between(r.get("inspectionDate"), startDate, endDate), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getFailedInspections(int page, int size) {
        log.debug("Fetching failed motorcycle inspections");

        return list((r, q, cb) -> cb.isFalse(r.get("passed")), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsRequiringRepair(int page, int size) {
        log.debug("Fetching motorcycle inspections requiring repair");

        return list((r, q, cb) -> cb.isTrue(r.get("requiresRepair")), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsWithAccidentHistory(int page, int size) {
        log.debug("Fetching motorcycle inspections with accident history");

        return list((r, q, cb) -> cb.isTrue(r.get("hasAccidentHistory")), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleInspectionResponse> getInspectionsByCondition(String condition, int page, int size) {
        log.debug("Fetching motorcycle inspections with condition: {}", condition);

        return list((r, q, cb) -> cb.equal(r.get("overallCondition"), condition), page, size);
    }

    /** {@code INSPECTION_FAILED} to the active store managers, after commit. */
    private void notifyFailed(Long inspectionId, Long motorcycleId) {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("inspectionId", inspectionId);
        data.put("vehicleType", "Motorcycle");
        data.put("vehicleId", motorcycleId);
        notificationEventHelper.notifyAfterCommit(
                com.wheelshiftpro.service.notifications.ActiveRecipients.idsWithRoles(employeeRepository,
                        com.wheelshiftpro.enums.rbac.RoleType.STORE_MANAGER),
                com.wheelshiftpro.enums.notifications.NotificationEventType.INSPECTION_FAILED,
                "MotorcycleInspection", inspectionId, data);
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    private PageResponse<MotorcycleInspectionResponse> buildPageResponse(Page<MotorcycleInspection> page) {
        List<MotorcycleInspectionResponse> content = motorcycleInspectionMapper.toResponseList(page.getContent());

        return PageResponse.<MotorcycleInspectionResponse>builder()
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

    /**
     * One page of inspections matching {@code criteria}, newest first, restricted to the employee's data scope
     * inside the query (so paging and totals only count visible rows).
     */
    private PageResponse<MotorcycleInspectionResponse> list(Specification<MotorcycleInspection> criteria,
                                                            int page, int size) {
        Pageable pageable = PageRequests.of(page, size, Sort.by("inspectionDate").descending());
        return buildPageResponse(page(criteria, pageable,
                () -> motorcycleInspectionRepository.findAll(criteria, pageable)));
    }

    /** {@code <attribute>.id = id}, e.g. the inspected motorcycle or the inspector. */
    private static Specification<MotorcycleInspection> attributeEquals(String attribute, Long id) {
        return (r, q, cb) -> cb.equal(r.get(attribute).get("id"), id);
    }

    /** Inspections follow the inspected vehicle's storage location. */
    public static Specification<MotorcycleInspection> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.vehicleLocation(scope, null, "motorcycle");
    }

    /** Motorcycles in stock (not SOLD or EXPORTED) with no inspection on or after {@code cutoff}; like the car rule. */
    public static Specification<Motorcycle> requiringInspection(java.time.LocalDate cutoff) {
        return (root, query, cb) -> {
            var recent = query.subquery(Long.class);
            var inspection = recent.from(MotorcycleInspection.class);
            recent.select(inspection.<Long>get("id")).where(
                    cb.equal(inspection.get("motorcycle"), root),
                    cb.greaterThanOrEqualTo(inspection.get("inspectionDate"), cutoff));
            return cb.and(cb.not(root.get("status").in(com.wheelshiftpro.enums.MotorcycleStatus.SOLD,
                    com.wheelshiftpro.enums.MotorcycleStatus.EXPORTED)), cb.not(cb.exists(recent)));
        };
    }

    private void assertInScope(MotorcycleInspection inspection) {
        dataScopeFilter.check(scope -> scope.allowsVehicle(null, inspection.getMotorcycle()), null, null);
    }

    private void assertVehicleInScope(Long vehicleId) {
        dataScopeFilter.check(scope -> motorcycleRepository.exists(
                ScopeSpecifications.<Motorcycle>vehicles(scope).and((r, q, cb) -> cb.equal(r.get("id"), vehicleId))),
                null, vehicleId);
    }

    private Page<MotorcycleInspection> page(Specification<MotorcycleInspection> criteria, Pageable pageable, Supplier<Page<MotorcycleInspection>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> motorcycleInspectionRepository.findAll(criteria.and(scopeSpec(scope)), pageable))
                .orElseGet(unrestricted);
    }
}
