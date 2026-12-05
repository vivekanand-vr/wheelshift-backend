package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.dto.request.StorageLocationRequest;
import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.MotorcycleResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.StorageLocationResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.CarMapper;
import com.wheelshiftpro.mapper.MotorcycleMapper;
import com.wheelshiftpro.mapper.StorageLocationMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.StorageLocationService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.wheelshiftpro.utils.ScopeSpecifications;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class StorageLocationServiceImpl implements StorageLocationService {

    private final StorageLocationRepository storageLocationRepository;
    private final StorageLocationMapper storageLocationMapper;
    private final CarMapper carMapper;
    private final MotorcycleMapper motorcycleMapper;
    private final EmployeeRepository employeeRepository;
    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    public StorageLocationResponse createStorageLocation(StorageLocationRequest request) {
        log.debug("Creating storage location: {}", request.getName());
        
        if (storageLocationRepository.existsByName(request.getName())) {
            throw new DuplicateResourceException("StorageLocation", "name", request.getName());
        }

        StorageLocation location = storageLocationMapper.toEntity(request);
        StorageLocation saved = storageLocationRepository.save(location);

        auditService.log(AuditCategory.STORAGE_LOCATION, saved.getId(), "CREATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Name: " + saved.getName());
        log.info("Created storage location with ID: {}", saved.getId());
        return storageLocationMapper.toResponse(saved);
    }

    @Override
    public StorageLocationResponse updateStorageLocation(Long id, StorageLocationRequest request) {
        log.debug("Updating storage location ID: {}", id);
        
        StorageLocation location = storageLocationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", id));
        dataScopeFilter.assertLocationAllowed(location.getId(), null, null);

        if (request.getName() != null &&
                storageLocationRepository.existsByNameAndIdNot(request.getName(), id)) {
            throw new DuplicateResourceException("StorageLocation", "name", request.getName());
        }

        if (request.getTotalCapacity() != null &&
            request.getTotalCapacity() < location.getCurrentVehicleCount()) {
            throw new BusinessException(
                    "Cannot reduce capacity below current vehicle count: " + location.getCurrentVehicleCount(),
                    "CAPACITY_BELOW_CURRENT_COUNT");
        }

        storageLocationMapper.updateEntityFromRequest(request, location);
        StorageLocation updated = storageLocationRepository.save(location);

        auditService.log(AuditCategory.STORAGE_LOCATION, id, "UPDATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Name: " + updated.getName());
        log.info("Updated storage location ID: {}", id);
        return storageLocationMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public StorageLocationResponse getStorageLocationById(Long id) {
        log.debug("Fetching storage location ID: {}", id);
        
        StorageLocation location = storageLocationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", id));
        dataScopeFilter.assertLocationAllowed(location.getId(), null, null);

        dataScopeFilter.assertLocationAllowed(location.getId(), null, null);
        
        return storageLocationMapper.toResponse(location);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<StorageLocationResponse> getAllStorageLocations(int page, int size) {
        log.debug("Fetching all storage locations - page: {}, size: {}", page, size);
        
        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<StorageLocation> locationsPage = dataScopeFilter.restriction()
                .map(scope -> storageLocationRepository.findAll(ScopeSpecifications.<StorageLocation>storageLocations(scope), pageable))
                .orElseGet(() -> storageLocationRepository.findAll(pageable));
        
        return buildPageResponse(locationsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StorageLocationResponse> getAvailableStorageLocations() {
        log.debug("Fetching available storage locations");
        
        List<StorageLocation> locations = storageLocationRepository.findAvailableLocations().stream()
                .filter(l -> dataScopeFilter.restriction().map(scope -> scope.allowsLocation(l.getId())).orElse(true))
                .toList();
        return storageLocationMapper.toResponseList(locations);
    }

    @Override
    public void deleteStorageLocation(Long id) {
        log.debug("Deleting storage location ID: {}", id);
        
        StorageLocation location = storageLocationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", id));
        dataScopeFilter.assertLocationAllowed(location.getId(), null, null);

        if (location.getCurrentVehicleCount() > 0) {
            throw new BusinessException(
                    "Cannot delete storage location. Vehicles are currently assigned.",
                    "LOCATION_HAS_VEHICLES");
        }

        storageLocationRepository.delete(location);
        auditService.log(AuditCategory.STORAGE_LOCATION, id, "DELETE",
                AuditLevel.HIGH, resolveCurrentEmployee(), "Name: " + location.getName());
        log.info("Deleted storage location ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarResponse> getCarsAtLocation(Long locationId, int page, int size) {
        log.debug("Fetching cars at location ID: {}", locationId);

        dataScopeFilter.assertLocationAllowed(locationId, null, null);

        if (!storageLocationRepository.existsById(locationId)) {
            throw new ResourceNotFoundException("StorageLocation", "id", locationId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        Page<Car> carPage = carRepository.findByStorageLocationId(locationId, pageable);

        return PageResponse.<CarResponse>builder()
                .content(carMapper.toResponseList(carPage.getContent()))
                .pageNumber(carPage.getNumber())
                .pageSize(carPage.getSize())
                .totalElements(carPage.getTotalElements())
                .totalPages(carPage.getTotalPages())
                .first(carPage.isFirst())
                .last(carPage.isLast())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<MotorcycleResponse> getMotorcyclesAtLocation(Long locationId, int page, int size) {
        log.debug("Fetching motorcycles at location ID: {}", locationId);

        dataScopeFilter.assertLocationAllowed(locationId, null, null);

        if (!storageLocationRepository.existsById(locationId)) {
            throw new ResourceNotFoundException("StorageLocation", "id", locationId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("createdAt").descending());
        Page<Motorcycle> motorcyclePage = motorcycleRepository.findByStorageLocationId(locationId, pageable);

        return PageResponse.<MotorcycleResponse>builder()
                .content(motorcycleMapper.toResponseList(motorcyclePage.getContent()))
                .pageNumber(motorcyclePage.getNumber())
                .pageSize(motorcyclePage.getSize())
                .totalElements(motorcyclePage.getTotalElements())
                .totalPages(motorcyclePage.getTotalPages())
                .first(motorcyclePage.isFirst())
                .last(motorcyclePage.isLast())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAvailableCapacity(Long locationId) {
        log.debug("Checking capacity for location ID: {}", locationId);
        
        StorageLocation location = storageLocationRepository.findById(locationId)
                .orElseThrow(() -> new ResourceNotFoundException("StorageLocation", "id", locationId));
        dataScopeFilter.assertLocationAllowed(location.getId(), null, null);
        
        return location.hasCapacity();
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    private PageResponse<StorageLocationResponse> buildPageResponse(Page<StorageLocation> page) {
        List<StorageLocationResponse> content = storageLocationMapper.toResponseList(page.getContent());
        
        return PageResponse.<StorageLocationResponse>builder()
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
