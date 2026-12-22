package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.StorageLocationOccupancy;
import com.wheelshiftpro.service.VehicleStatusRules;
import com.wheelshiftpro.enums.VehicleType;

import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import com.wheelshiftpro.utils.ScopeSpecifications;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.dto.request.MotorcycleRequest;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.entity.MotorcycleMovement;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.MotorcycleMapper;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.MotorcycleModelRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.MotorcycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class MotorcycleServiceImpl implements MotorcycleService {

    private final MotorcycleRepository motorcycleRepository;
    private final MotorcycleModelRepository motorcycleModelRepository;
    private final StorageLocationRepository storageLocationRepository;
    private final MotorcycleMovementRepository motorcycleMovementRepository;
    private final FinancialTransactionRepository financialTransactionRepository;
    private final EmployeeRepository employeeRepository;
    private final MotorcycleMapper motorcycleMapper;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MotorcycleResponse createMotorcycle(MotorcycleRequest request) {
        log.debug("Creating motorcycle with VIN: {}", request.getVinNumber());

        dataScopeFilter.assertLocationAllowed(request.getStorageLocationId(), null, null);
        VehicleStatusRules.validateInitialMotorcycleStatus(request.getStatus());

        if (motorcycleRepository.existsByVinNumber(request.getVinNumber())) {
            throw new DuplicateResourceException("Motorcycle", "VIN", request.getVinNumber());
        }

        if (request.getRegistrationNumber() != null &&
                motorcycleRepository.existsByRegistrationNumber(request.getRegistrationNumber())) {
            throw new DuplicateResourceException("Motorcycle", "Registration Number", request.getRegistrationNumber());
        }

        MotorcycleModel motorcycleModel = motorcycleModelRepository.findById(request.getMotorcycleModelId())
                .orElseThrow(() -> new ResourceNotFoundException("MotorcycleModel", "id", request.getMotorcycleModelId()));

        StorageLocation location = null;
        if (request.getStorageLocationId() != null) {
            location = storageLocationRepository.findById(request.getStorageLocationId())
                    .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id",
                            request.getStorageLocationId()));
            if (!location.hasCapacity()) {
                throw new BusinessException("Storage location has reached maximum capacity", "LOCATION_FULL");
            }
        }

        Motorcycle motorcycle = motorcycleMapper.toEntity(request);
        motorcycle.setMotorcycleModel(motorcycleModel);
        motorcycle.setStorageLocation(location);
        if (motorcycle.getStatus() == null) {
            motorcycle.setStatus(MotorcycleStatus.AVAILABLE);
        }

        // Take the slot first (409 LOCATION_FULL), so a full location never gets the motorcycle
        if (StorageLocationOccupancy.occupiesSlot(motorcycle.getStatus())) {
            StorageLocationOccupancy.occupy(storageLocationRepository, location, VehicleType.MOTORCYCLE);
        }
        Motorcycle saved = motorcycleRepository.save(motorcycle);

        log.info("Created motorcycle with ID: {} and VIN: {}", saved.getId(), saved.getVinNumber());
        auditService.log(AuditCategory.MOTORCYCLE, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "VIN: " + saved.getVinNumber());
        return motorcycleMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public MotorcycleResponse getMotorcycleById(Long id) {
        log.debug("Fetching motorcycle ID: {}", id);

        Motorcycle motorcycle = motorcycleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", id));

        assertMotorcycleInScope(motorcycle);

        return motorcycleMapper.toResponse(motorcycle);
    }

    @Override
    @Transactional(readOnly = true)
    public MotorcycleResponse getMotorcycleByVin(String vinNumber) {
        log.debug("Fetching motorcycle by VIN: {}", vinNumber);

        Motorcycle motorcycle = motorcycleRepository.findByVinNumber(vinNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "vinNumber", vinNumber));

        assertMotorcycleInScope(motorcycle);

        return motorcycleMapper.toResponse(motorcycle);
    }

    @Override
    @Transactional(readOnly = true)
    public MotorcycleResponse getMotorcycleByRegistration(String registrationNumber) {
        log.debug("Fetching motorcycle by registration: {}", registrationNumber);

        Motorcycle motorcycle = motorcycleRepository.findByRegistrationNumber(registrationNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "registrationNumber", registrationNumber));

        assertMotorcycleInScope(motorcycle);

        return motorcycleMapper.toResponse(motorcycle);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleResponse> getAllMotorcycles(int page, int size, String sortBy, String sortDir) {
        Sort.Direction direction = sortDir.equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC;
        Pageable pageable = PageRequests.of(page, size, Sort.by(direction, sortBy != null ? sortBy : "createdAt"));

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        Page<Motorcycle> motorcyclesPage = scope.isPresent()
                ? motorcycleRepository.findAll(ScopeSpecifications.<Motorcycle>locationScope(scope.get()), pageable)
                : motorcycleRepository.findAll(pageable);

        return buildPageResponse(motorcyclesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getMotorcyclesByStatus(MotorcycleStatus status) {
        log.debug("Fetching motorcycles with status: {}", status);

        List<Motorcycle> motorcycles = inScope(motorcycleRepository.findByStatus(status));
        return motorcycleMapper.toResponseList(motorcycles);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getMotorcyclesByStorageLocation(Long storageLocationId) {
        log.debug("Fetching motorcycles at location ID: {}", storageLocationId);

        List<Motorcycle> motorcycles = inScope(motorcycleRepository.findByStorageLocationId(storageLocationId));
        return motorcycleMapper.toResponseList(motorcycles);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getMotorcyclesByModel(Long motorcycleModelId) {
        log.debug("Fetching motorcycles by model ID: {}", motorcycleModelId);

        List<Motorcycle> motorcycles = inScope(motorcycleRepository.findByMotorcycleModelId(motorcycleModelId));
        return motorcycleMapper.toResponseList(motorcycles);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleResponse> searchMotorcycles(String searchTerm, String vin, MotorcycleStatus status,
            Long locationId, String make, String model, Integer minYear, Integer maxYear,
            BigDecimal minPrice, BigDecimal maxPrice, int page, int size) {
        log.debug("Searching motorcycles - term: {}, vin: {}, status: {}, location: {}, make: {}, model: {}",
                searchTerm, vin, status, locationId, make, model);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());

        // One specification for every caller; a location-scoped employee also gets their scope
        Specification<Motorcycle> spec = searchSpec(searchTerm, vin, status, locationId, make, model, minYear, maxYear,
                minPrice, maxPrice);
        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            spec = spec.and(ScopeSpecifications.<Motorcycle>locationScope(scope.get()));
        }
        return buildPageResponse(motorcycleRepository.findAll(spec, pageable));
    }

    /**
     * Motorcycle search filters, the same as for cars plus {@code term}, which looks in the VIN, registration
     * number, make and model. Text filters are case-insensitive partial matches. Null filters are ignored.
     */
    static Specification<Motorcycle> searchSpec(String term, String vin, MotorcycleStatus status, Long locationId,
                                                String make, String model, Integer minYear, Integer maxYear,
                                                BigDecimal minPrice, BigDecimal maxPrice) {
        Specification<Motorcycle> spec = (root, q, cb) -> cb.conjunction();
        if (term != null && !term.isBlank()) {
            String pattern = "%" + term.trim().toLowerCase() + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                    cb.like(cb.lower(root.get("vinNumber")), pattern),
                    cb.like(cb.lower(root.get("registrationNumber")), pattern),
                    cb.like(cb.lower(root.get("motorcycleModel").get("make")), pattern),
                    cb.like(cb.lower(root.get("motorcycleModel").get("model")), pattern)));
        }
        if (vin != null && !vin.isBlank()) {
            String pattern = "%" + vin.trim().toLowerCase() + "%";
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("vinNumber")), pattern));
        }
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        if (locationId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("storageLocation").get("id"), locationId));
        }
        if (make != null && !make.isBlank()) {
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("motorcycleModel").get("make")),
                    "%" + make.trim().toLowerCase() + "%"));
        }
        if (model != null && !model.isBlank()) {
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("motorcycleModel").get("model")),
                    "%" + model.trim().toLowerCase() + "%"));
        }
        if (minYear != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("manufactureYear"), minYear));
        }
        if (maxYear != null) {
            spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.get("manufactureYear"), maxYear));
        }
        if (minPrice != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("sellingPrice"), minPrice));
        }
        if (maxPrice != null) {
            spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.get("sellingPrice"), maxPrice));
        }
        return spec;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleResponse> getMotorcyclesByPriceRange(
            BigDecimal minPrice, BigDecimal maxPrice, int page, int size) {
        Pageable pageable = PageRequests.of(page, size, Sort.by("sellingPrice").ascending());

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            Specification<Motorcycle> spec = ScopeSpecifications.<Motorcycle>locationScope(scope.get())
                    .and((root, q, cb) -> cb.between(root.get("sellingPrice"), minPrice, maxPrice));
            return buildPageResponse(motorcycleRepository.findAll(spec, pageable));
        }

        Page<Motorcycle> motorcyclesPage = motorcycleRepository.findByPriceRange(minPrice, maxPrice, pageable);

        return buildPageResponse(motorcyclesPage);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getAvailableMotorcycles() {
        log.debug("Fetching available motorcycles");

        List<Motorcycle> motorcycles = inScope(motorcycleRepository.findByStatus(MotorcycleStatus.AVAILABLE));
        return motorcycleMapper.toResponseList(motorcycles);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getMotorcyclesNeedingAttention() {
        log.debug("Fetching motorcycles needing attention");

        List<Motorcycle> motorcycles = inScope(motorcycleRepository.findMotorcyclesNeedingAttention());
        return motorcycleMapper.toResponseList(motorcycles);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MotorcycleResponse> getRecentlyAddedMotorcycles(int limit) {
        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            Pageable scoped = PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createdAt"));
            return motorcycleMapper.toResponseList(motorcycleRepository
                    .findAll(ScopeSpecifications.<Motorcycle>locationScope(scope.get()), scoped).getContent());
        }

        Pageable pageable = PageRequest.of(0, limit);
        Page<Motorcycle> motorcyclesPage = motorcycleRepository.findRecentlyAdded(pageable);
        return motorcycleMapper.toResponseList(motorcyclesPage.getContent());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MotorcycleResponse updateMotorcycle(Long id, MotorcycleRequest request) {
        log.debug("Updating motorcycle ID: {}", id);

        Motorcycle motorcycle = motorcycleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", id));

        assertMotorcycleInScope(motorcycle);

        // A status in the body follows the same rules as PUT /motorcycles/{id}/status (the mapper ignores it)
        MotorcycleStatus previousStatus = motorcycle.getStatus();
        boolean statusChange = request.getStatus() != null && request.getStatus() != previousStatus;
        if (statusChange) {
            VehicleStatusRules.validateManualMotorcycleChange(previousStatus, request.getStatus());
        }

        // Guard VIN uniqueness when it is being changed
        if (request.getVinNumber() != null && !request.getVinNumber().equals(motorcycle.getVinNumber()) &&
                motorcycleRepository.existsByVinNumber(request.getVinNumber())) {
            throw new DuplicateResourceException("Motorcycle", "VIN", request.getVinNumber());
        }

        // Guard registration-number uniqueness when it is being changed
        if (request.getRegistrationNumber() != null &&
                !request.getRegistrationNumber().equals(motorcycle.getRegistrationNumber()) &&
                motorcycleRepository.existsByRegistrationNumber(request.getRegistrationNumber())) {
            throw new DuplicateResourceException("Motorcycle", "Registration Number", request.getRegistrationNumber());
        }

        // Update model if provided
        if (request.getMotorcycleModelId() != null) {
            MotorcycleModel motorcycleModel = motorcycleModelRepository.findById(request.getMotorcycleModelId())
                    .orElseThrow(() -> new ResourceNotFoundException("MotorcycleModel", "id",
                            request.getMotorcycleModelId()));
            motorcycle.setMotorcycleModel(motorcycleModel);
        }

        // If the storage location is changing, use full move logic (count updates + movement record)
        if (request.getStorageLocationId() != null) {
            Long currentLocationId = motorcycle.getStorageLocation() != null
                    ? motorcycle.getStorageLocation().getId() : null;
            if (!request.getStorageLocationId().equals(currentLocationId)) {
                applyMotorcycleMove(motorcycle, request.getStorageLocationId());
            }
        }

        motorcycleMapper.updateEntityFromRequest(request, motorcycle);
        if (statusChange) {
            applyStatusChange(motorcycle, request.getStatus());
        }
        Motorcycle updated = motorcycleRepository.save(motorcycle);
        if (statusChange) {
            auditService.log(AuditCategory.MOTORCYCLE, id, "STATUS_CHANGE", AuditLevel.HIGH,
                    resolveCurrentEmployee(), "From " + previousStatus + " to " + request.getStatus());
        }

        log.info("Updated motorcycle ID: {}", id);
        auditService.log(AuditCategory.MOTORCYCLE, updated.getId(), "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), null);
        return motorcycleMapper.toResponse(updated);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MotorcycleResponse updateMotorcycleStatus(Long id, MotorcycleStatus status) {
        log.debug("Updating motorcycle ID: {} status to: {}", id, status);

        Motorcycle motorcycle = motorcycleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", id));

        assertMotorcycleInScope(motorcycle);

        MotorcycleStatus previousStatus = motorcycle.getStatus();

        // RESERVED and SOLD only through the reservation and sale workflows
        VehicleStatusRules.validateManualMotorcycleChange(previousStatus, status);

        applyStatusChange(motorcycle, status);
        Motorcycle updated = motorcycleRepository.save(motorcycle);

        log.info("Updated motorcycle ID: {} status to: {}", id, status);
        auditService.log(AuditCategory.MOTORCYCLE, id, "STATUS_CHANGE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "From " + previousStatus + " to " + status);
        return motorcycleMapper.toResponse(updated);
    }

    /** Sets a validated manual status. EXPORTED leaves stock (frees the slot); back from EXPORTED takes a slot again. */
    private void applyStatusChange(Motorcycle motorcycle, MotorcycleStatus status) {
        boolean wasInStock = StorageLocationOccupancy.occupiesSlot(motorcycle.getStatus());
        boolean inStock = StorageLocationOccupancy.occupiesSlot(status);
        if (wasInStock && !inStock) {
            StorageLocationOccupancy.release(storageLocationRepository, motorcycle.getStorageLocation(), VehicleType.MOTORCYCLE);
        } else if (!wasInStock && inStock) {
            StorageLocationOccupancy.occupy(storageLocationRepository, motorcycle.getStorageLocation(), VehicleType.MOTORCYCLE);
        }
        motorcycle.setStatus(status);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MotorcycleResponse moveMotorcycleToLocation(Long motorcycleId, Long locationId) {
        log.debug("Moving motorcycle ID: {} to location ID: {}", motorcycleId, locationId);

        Motorcycle motorcycle = motorcycleRepository.findById(motorcycleId)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", motorcycleId));

        assertMotorcycleInScope(motorcycle);

        if (motorcycle.getStorageLocation() != null
                && java.util.Objects.equals(motorcycle.getStorageLocation().getId(), locationId)) {
            return motorcycleMapper.toResponse(motorcycle); // already there: nothing to do
        }
        applyMotorcycleMove(motorcycle, locationId);

        Motorcycle updated = motorcycleRepository.save(motorcycle);
        log.info("Moved motorcycle ID: {} to location ID: {}", motorcycleId, locationId);
        return motorcycleMapper.toResponse(updated);
    }

    /**
     * Internal helper: move a motorcycle to a new location, update counts and create an audit movement record.
     * The motorcycle entity is NOT saved here — caller must save() after.
     */
    private void applyMotorcycleMove(Motorcycle motorcycle, Long newLocationId) {
        if (!StorageLocationOccupancy.occupiesSlot(motorcycle.getStatus())) {
            throw new BusinessException("A " + motorcycle.getStatus() + " motorcycle cannot be moved",
                    "INVALID_VEHICLE_STATUS");
        }
        StorageLocation newLocation = storageLocationRepository.findById(newLocationId)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", newLocationId));

        StorageLocation oldLocation = motorcycle.getStorageLocation();
        StorageLocationOccupancy.occupy(storageLocationRepository, newLocation, VehicleType.MOTORCYCLE);
        StorageLocationOccupancy.release(storageLocationRepository, oldLocation, VehicleType.MOTORCYCLE);

        Employee movedBy = resolveCurrentEmployee();

        MotorcycleMovement movement = MotorcycleMovement.builder()
                .motorcycle(motorcycle)
                .fromLocation(oldLocation)
                .toLocation(newLocation)
                .movedAt(LocalDateTime.now())
                .movedBy(movedBy)
                .build();
        motorcycleMovementRepository.save(movement);
        auditService.log(AuditCategory.MOTORCYCLE, motorcycle.getId(), "MOVE", AuditLevel.REGULAR, movedBy,
                "From location " + (oldLocation != null ? oldLocation.getId() : "none")
                        + " to " + newLocation.getId());

        motorcycle.setStorageLocation(newLocation);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMotorcycle(Long id) {
        log.debug("Deleting motorcycle ID: {}", id);

        Motorcycle motorcycle = motorcycleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", id));

        assertMotorcycleInScope(motorcycle);

        if (motorcycle.getStatus() == MotorcycleStatus.RESERVED ||
                motorcycle.getStatus() == MotorcycleStatus.SOLD) {
            throw new BusinessException("Cannot delete motorcycle with status: " + motorcycle.getStatus(),
                    "INVALID_MOTORCYCLE_STATUS");
        }

        if (financialTransactionRepository.existsByMotorcycleId(id)) {
            throw new BusinessException(
                    "Cannot delete motorcycle with existing financial transactions",
                    "MOTORCYCLE_HAS_TRANSACTIONS");
        }

        if (StorageLocationOccupancy.occupiesSlot(motorcycle.getStatus())) {
            StorageLocationOccupancy.release(storageLocationRepository, motorcycle.getStorageLocation(),
                    VehicleType.MOTORCYCLE);
        }

        String vinNumber = motorcycle.getVinNumber();
        motorcycleRepository.delete(motorcycle);
        auditService.log(AuditCategory.MOTORCYCLE, id, "DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "VIN: " + vinNumber);
        log.info("Deleted motorcycle ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public Long countMotorcyclesByStatus(MotorcycleStatus status) {
        log.debug("Counting motorcycles with status: {}", status);
        return dataScopeFilter.locationRestriction()
                .map(s -> motorcycleRepository.count(ScopeSpecifications.<Motorcycle>locationScope(s)
                        .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                .orElseGet(() -> motorcycleRepository.countByStatus(status));
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getTotalInventoryValue() {
        log.debug("Calculating total motorcycle inventory value");

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            return scopedPrices(scope.get(), true, Motorcycle::getPurchasePrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        BigDecimal total = motorcycleRepository.getTotalInventoryValue();
        return total != null ? total : BigDecimal.ZERO;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getAverageSellingPrice() {
        log.debug("Calculating average motorcycle selling price");

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            List<BigDecimal> prices = scopedPrices(scope.get(), false, Motorcycle::getSellingPrice).toList();
            return prices.isEmpty() ? BigDecimal.ZERO
                    : prices.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                            .divide(BigDecimal.valueOf(prices.size()), 2, java.math.RoundingMode.HALF_UP);
        }
        BigDecimal average = motorcycleRepository.getAverageSellingPrice();
        return average != null ? average : BigDecimal.ZERO;
    }

    /** Prices of the motorcycles in scope, matching the populations of the repository aggregates. */
    private java.util.stream.Stream<BigDecimal> scopedPrices(LocationScope scope, boolean unsoldOnly,
                                                             java.util.function.Function<Motorcycle, BigDecimal> price) {
        Specification<Motorcycle> spec = ScopeSpecifications.locationScope(scope);
        if (unsoldOnly) {
            spec = spec.and((r, q, cb) -> cb.notEqual(r.get("status"), MotorcycleStatus.SOLD));
        }
        return motorcycleRepository.findAll(spec).stream()
                .map(price)
                .filter(java.util.Objects::nonNull);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByVin(String vinNumber) {
        return motorcycleRepository.existsByVinNumber(vinNumber);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByRegistration(String registrationNumber) {
        return motorcycleRepository.existsByRegistrationNumber(registrationNumber);
    }

    /** Returns the Employee proxy for the currently authenticated user, or null for system actions. */
    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails userDetails) {
            return employeeRepository.getReferenceById(userDetails.getId());
        }
        return null;
    }

    /** 403 {@code DATA_SCOPE_DENIED} unless the location is in the employee's scope (or an ACL grants READ). */
    private void assertMotorcycleInScope(Motorcycle motorcycle) {
        Long locationId = motorcycle.getStorageLocation() != null ? motorcycle.getStorageLocation().getId() : null;
        // Motorcycles are not an ACL resource type, so there is no per-record exception
        dataScopeFilter.assertLocationAllowed(locationId, null, null);
    }

    /** Keeps only the motorcycles at locations the current employee may see. */
    private List<Motorcycle> inScope(List<Motorcycle> motorcycles) {
        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isEmpty()) {
            return motorcycles;
        }
        return motorcycles.stream()
                .filter(m -> scope.get().allows(m.getStorageLocation() != null ? m.getStorageLocation().getId() : null))
                .toList();
    }

    private PageResponse<MotorcycleResponse> buildPageResponse(Page<Motorcycle> page) {
        List<MotorcycleResponse> content = motorcycleMapper.toResponseList(page.getContent());

        return PageResponse.<MotorcycleResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }
}
