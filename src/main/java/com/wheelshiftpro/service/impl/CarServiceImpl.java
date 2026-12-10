package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.StorageLocationOccupancy;
import com.wheelshiftpro.service.VehicleStatusRules;
import com.wheelshiftpro.enums.VehicleType;

import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import com.wheelshiftpro.utils.ScopeSpecifications;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.LocationScope;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import java.util.LinkedHashMap;
import com.wheelshiftpro.dto.response.InventoryStatisticsResponse;
import com.wheelshiftpro.dto.request.CarRequest;
import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.CarMovement;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.CarMapper;
import com.wheelshiftpro.repository.CarModelRepository;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.FinancialTransactionRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.CarService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class CarServiceImpl implements CarService {

    private final CarRepository carRepository;
    private final CarModelRepository carModelRepository;
    private final StorageLocationRepository storageLocationRepository;
    private final CarMovementRepository carMovementRepository;
    private final FinancialTransactionRepository financialTransactionRepository;
    private final EmployeeRepository employeeRepository;
    private final CarMapper carMapper;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarResponse createCar(CarRequest request) {
        log.debug("Creating car with VIN: {}", request.getVinNumber());

        dataScopeFilter.assertLocationAllowed(request.getStorageLocationId(), null, null);
        VehicleStatusRules.validateInitialCarStatus(request.getStatus());

        if (carRepository.existsByVinNumber(request.getVinNumber())) {
            throw new DuplicateResourceException("Car", "VIN", request.getVinNumber());
        }

        if (request.getRegistrationNumber() != null &&
                carRepository.existsByRegistrationNumber(request.getRegistrationNumber())) {
            throw new DuplicateResourceException("Car", "Registration Number", request.getRegistrationNumber());
        }

        CarModel carModel = carModelRepository.findById(request.getCarModelId())
                .orElseThrow(() -> new ResourceNotFoundException("CarModel", "id", request.getCarModelId()));

        StorageLocation location = null;
        if (request.getStorageLocationId() != null) {
            location = storageLocationRepository.findById(request.getStorageLocationId())
                    .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id",
                            request.getStorageLocationId()));
            if (!location.hasCapacity()) {
                throw new BusinessException("Storage location has reached maximum capacity", "LOCATION_FULL");
            }
        }

        Car car = carMapper.toEntity(request);
        car.setCarModel(carModel);
        car.setStorageLocation(location);
        if (car.getStatus() == null) {
            car.setStatus(CarStatus.AVAILABLE);
        }

        // Take the slot first (409 LOCATION_FULL), so a full location never gets the car
        if (StorageLocationOccupancy.occupiesSlot(car.getStatus())) {
            StorageLocationOccupancy.occupy(storageLocationRepository, location, VehicleType.CAR);
        }
        Car saved = carRepository.save(car);

        log.info("Created car with ID: {} and VIN: {}", saved.getId(), saved.getVinNumber());
        auditService.log(AuditCategory.CAR, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "VIN: " + saved.getVinNumber());
        return carMapper.toResponse(saved);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarResponse updateCar(Long id, CarRequest request) {
        log.debug("Updating car ID: {}", id);

        Car car = carRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", id));

        assertCarInScope(car);

        // A status in the body follows the same rules as PUT /cars/{id}/status (the mapper ignores it)
        CarStatus previousStatus = car.getStatus();
        boolean statusChange = request.getStatus() != null && request.getStatus() != previousStatus;
        if (statusChange) {
            VehicleStatusRules.validateManualCarChange(previousStatus, request.getStatus());
        }

        // Guard VIN uniqueness when it is being changed
        if (request.getVinNumber() != null && !request.getVinNumber().equals(car.getVinNumber())) {
            if (carRepository.existsByVinNumberAndIdNot(request.getVinNumber(), id)) {
                throw new DuplicateResourceException("Car", "VIN", request.getVinNumber());
            }
        }

        // Guard registration-number uniqueness when it is being changed
        if (request.getRegistrationNumber() != null &&
                !request.getRegistrationNumber().equals(car.getRegistrationNumber())) {
            if (carRepository.existsByRegistrationNumberAndIdNot(request.getRegistrationNumber(), id)) {
                throw new DuplicateResourceException("Car", "Registration Number", request.getRegistrationNumber());
            }
        }

        // Update car model if provided
        if (request.getCarModelId() != null) {
            CarModel carModel = carModelRepository.findById(request.getCarModelId())
                    .orElseThrow(() -> new ResourceNotFoundException("CarModel", "id", request.getCarModelId()));
            car.setCarModel(carModel);
        }

        // If the storage location is changing, use full move logic (count updates + movement record)
        if (request.getStorageLocationId() != null) {
            Long currentLocationId = car.getStorageLocation() != null ? car.getStorageLocation().getId() : null;
            if (!request.getStorageLocationId().equals(currentLocationId)) {
                applyCarMove(car, request.getStorageLocationId());
            }
        }

        carMapper.updateEntityFromRequest(request, car);
        if (statusChange) {
            car.setStatus(request.getStatus());
        }
        Car updated = carRepository.save(car);
        if (statusChange) {
            auditService.log(AuditCategory.CAR, id, "STATUS_CHANGE", AuditLevel.HIGH,
                    resolveCurrentEmployee(), "From " + previousStatus + " to " + request.getStatus());
        }

        log.info("Updated car ID: {}", id);
        auditService.log(AuditCategory.CAR, updated.getId(), "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), null);
        return carMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public CarResponse getCarById(Long id) {
        log.debug("Fetching car ID: {}", id);

        Car car = carRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", id));

        assertCarInScope(car);

        return carMapper.toResponse(car);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarResponse> getAllCars(int page, int size) {
        log.debug("Fetching all cars - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        Page<Car> carsPage = scope.isPresent()
                ? carRepository.findAll(ScopeSpecifications.<Car>locationScope(scope.get()), pageable)
                : carRepository.findAll(pageable);

        return buildPageResponse(carsPage);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCar(Long id) {
        log.debug("Deleting car ID: {}", id);

        Car car = carRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", id));

        assertCarInScope(car);

        if (car.getStatus() == CarStatus.RESERVED || car.getStatus() == CarStatus.SOLD) {
            throw new BusinessException("Cannot delete car with status: " + car.getStatus(), "INVALID_CAR_STATUS");
        }

        if (financialTransactionRepository.existsByCarId(id)) {
            throw new BusinessException(
                    "Cannot delete car with existing financial transactions", "CAR_HAS_TRANSACTIONS");
        }

        if (StorageLocationOccupancy.occupiesSlot(car.getStatus())) {
            StorageLocationOccupancy.release(storageLocationRepository, car.getStorageLocation(), VehicleType.CAR);
        }

        String vinNumber = car.getVinNumber();
        carRepository.delete(car);
        auditService.log(AuditCategory.CAR, id, "DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "VIN: " + vinNumber);
        log.info("Deleted car ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarResponse> searchCars(String vin, CarStatus status, Long locationId, String make,
            String model, Integer minYear, Integer maxYear,
            BigDecimal minPrice, BigDecimal maxPrice,
            int page, int size) {
        log.debug("Searching cars - vin: {}, status: {}, location: {}, make: {}, model: {}",
                vin, status, locationId, make, model);

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());

        // One specification for every caller; a location-scoped employee also gets their scope
        Specification<Car> spec = searchSpec(vin, status, locationId, make, model, minYear, maxYear, minPrice, maxPrice);
        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            spec = spec.and(ScopeSpecifications.<Car>locationScope(scope.get()));
        }
        return buildPageResponse(carRepository.findAll(spec, pageable));
    }

    /** Car search filters; text filters are case-insensitive partial matches. Null filters are ignored. */
    static Specification<Car> searchSpec(String vin, CarStatus status, Long locationId, String make, String model,
                                         Integer minYear, Integer maxYear, BigDecimal minPrice, BigDecimal maxPrice) {
        Specification<Car> spec = (root, q, cb) -> cb.conjunction();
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
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("carModel").get("make")),
                    "%" + make.toLowerCase() + "%"));
        }
        if (model != null && !model.isBlank()) {
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("carModel").get("model")),
                    "%" + model.toLowerCase() + "%"));
        }
        if (minYear != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("year"), minYear));
        }
        if (maxYear != null) {
            spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.get("year"), maxYear));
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
    public CarResponse getCarByVin(String vinNumber) {
        log.debug("Fetching car by VIN: {}", vinNumber);

        Car car = carRepository.findByVinNumber(vinNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "vinNumber", vinNumber));

        assertCarInScope(car);

        return carMapper.toResponse(car);
    }

    @Override
    @Transactional(readOnly = true)
    public CarResponse getCarByRegistration(String registrationNumber) {
        log.debug("Fetching car by registration: {}", registrationNumber);

        Car car = carRepository.findByRegistrationNumber(registrationNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "registrationNumber", registrationNumber));

        assertCarInScope(car);

        return carMapper.toResponse(car);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarResponse moveCarToLocation(Long carId, Long locationId) {
        log.debug("Moving car ID: {} to location ID: {}", carId, locationId);

        Car car = carRepository.findById(carId)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", carId));

        assertCarInScope(car);

        dataScopeFilter.assertLocationAllowed(locationId, null, null);
        if (car.getStorageLocation() != null && java.util.Objects.equals(car.getStorageLocation().getId(), locationId)) {
            return carMapper.toResponse(car); // already there: no move, no count change, no movement record
        }
        applyCarMove(car, locationId);

        Car updated = carRepository.save(car);
        log.info("Moved car ID: {} to location ID: {}", carId, locationId);
        return carMapper.toResponse(updated);
    }

    /**
     * Internal helper: move a car to a new location, update counts and create an audit movement record.
     * The car entity is NOT saved here — caller must save() after.
     */
    private void applyCarMove(Car car, Long newLocationId) {
        if (!StorageLocationOccupancy.occupiesSlot(car.getStatus())) {
            throw new BusinessException("A sold car cannot be moved", "INVALID_VEHICLE_STATUS");
        }
        StorageLocation newLocation = storageLocationRepository.findById(newLocationId)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", newLocationId));

        StorageLocation oldLocation = car.getStorageLocation();
        StorageLocationOccupancy.occupy(storageLocationRepository, newLocation, VehicleType.CAR);
        StorageLocationOccupancy.release(storageLocationRepository, oldLocation, VehicleType.CAR);

        Employee movedBy = resolveCurrentEmployee();

        CarMovement movement = CarMovement.builder()
                .car(car)
                .fromLocation(oldLocation)
                .toLocation(newLocation)
                .movedAt(LocalDateTime.now())
                .movedBy(movedBy)
                .build();
        carMovementRepository.save(movement);
        auditService.log(AuditCategory.CAR, car.getId(), "MOVE", AuditLevel.REGULAR, movedBy,
                "From location " + (oldLocation != null ? oldLocation.getId() : "none")
                        + " to " + newLocation.getId());

        car.setStorageLocation(newLocation);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarResponse updateCarStatus(Long carId, CarStatus newStatus) {
        log.debug("Updating car ID: {} status to: {}", carId, newStatus);

        Car car = carRepository.findById(carId)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", carId));

        assertCarInScope(car);

        // Capture old status before mutation for audit detail
        CarStatus previousStatus = car.getStatus();

        // RESERVED and SOLD only through the reservation and sale workflows
        VehicleStatusRules.validateManualCarChange(previousStatus, newStatus);

        car.setStatus(newStatus);
        Car updated = carRepository.save(car);

        log.info("Updated car ID: {} status to: {}", carId, newStatus);
        auditService.log(AuditCategory.CAR, carId, "STATUS_CHANGE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "From " + previousStatus + " to " + newStatus);
        return carMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryStatisticsResponse getInventoryStatistics() {
        log.debug("Calculating inventory statistics");

        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (CarStatus status : CarStatus.values()) {
            byStatus.put(status.name(), scope
                    .map(s -> carRepository.count(ScopeSpecifications.<Car>locationScope(s)
                            .and((r, q, cb) -> cb.equal(r.get("status"), status))))
                    .orElseGet(() -> carRepository.countByStatus(status)));
        }

        return InventoryStatisticsResponse.builder()
                .totalCars(scope.map(s -> carRepository.count(ScopeSpecifications.<Car>locationScope(s)))
                        .orElseGet(carRepository::count))
                .availableCars(byStatus.get(CarStatus.AVAILABLE.name()))
                .reservedCars(byStatus.get(CarStatus.RESERVED.name()))
                .soldCars(byStatus.get(CarStatus.SOLD.name()))
                .maintenanceCars(byStatus.get(CarStatus.MAINTENANCE.name()))
                .byStatus(byStatus)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateInventoryValue() {
        log.debug("Calculating total inventory value");

        // A location-scoped employee sees the value of the stock at their locations only
        Optional<LocationScope> scope = dataScopeFilter.locationRestriction();
        if (scope.isPresent()) {
            Specification<Car> inStock = ScopeSpecifications.<Car>locationScope(scope.get())
                    .and((r, q, cb) -> r.get("status").in(CarStatus.AVAILABLE, CarStatus.RESERVED));
            return carRepository.findAll(inStock).stream()
                    .map(Car::getPurchasePrice)
                    .filter(java.util.Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        BigDecimal total = carRepository.calculateTotalInventoryValue();
        return total != null ? total : BigDecimal.ZERO;
    }

    /** Returns the Employee proxy for the currently authenticated user, or null for system actions. */
    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails userDetails) {
            return employeeRepository.getReferenceById(userDetails.getId());
        }
        return null;
    }

    /** 403 {@code DATA_SCOPE_DENIED} unless the car's location is in the employee's scope (or an ACL grants READ). */
    private void assertCarInScope(Car car) {
        Long locationId = car.getStorageLocation() != null ? car.getStorageLocation().getId() : null;
        dataScopeFilter.assertLocationAllowed(locationId, ResourceType.CAR, car.getId());
    }

    private PageResponse<CarResponse> buildPageResponse(Page<Car> page) {
        List<CarResponse> content = carMapper.toResponseList(page.getContent());

        return PageResponse.<CarResponse>builder()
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
