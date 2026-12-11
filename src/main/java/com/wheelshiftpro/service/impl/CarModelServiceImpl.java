package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.request.CarModelRequest;
import com.wheelshiftpro.dto.response.CarModelResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.FuelType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.CarModelMapper;
import com.wheelshiftpro.repository.CarModelRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.CarModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class CarModelServiceImpl implements CarModelService {

    private final CarModelRepository carModelRepository;
    private final CarModelMapper carModelMapper;
    private final AuditService auditService;
    private final EmployeeRepository employeeRepository;

    @CacheEvict(cacheNames = "carModels", allEntries = true)
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarModelResponse createCarModel(CarModelRequest request) {
        log.debug("Creating car model: {} {} {}", request.getMake(), request.getModel(), request.getVariant());
        
        if (carModelRepository.existsByMakeAndModelAndVariant(
                request.getMake(), request.getModel(), request.getVariant())) {
            throw new DuplicateResourceException("CarModel", "make-model-variant", 
                    request.getMake() + " " + request.getModel() + " " + request.getVariant());
        }

        CarModel carModel = carModelMapper.toEntity(request);
        CarModel saved = carModelRepository.save(carModel);
        
        log.info("Created car model with ID: {}", saved.getId());
        auditService.log(AuditCategory.CAR, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), saved.getMake() + " " + saved.getModel() + " " + saved.getVariant());
        return carModelMapper.toResponse(saved);
    }

    @CacheEvict(cacheNames = "carModels", allEntries = true)
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarModelResponse updateCarModel(Long id, CarModelRequest request) {
        log.debug("Updating car model ID: {}", id);
        
        CarModel carModel = carModelRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CarModel", "id", id));

        if (request.getMake() != null && request.getModel() != null && request.getVariant() != null) {
            if (carModelRepository.existsByMakeAndModelAndVariantAndIdNot(
                    request.getMake(), request.getModel(), request.getVariant(), id)) {
                throw new DuplicateResourceException("CarModel", "make-model-variant",
                        request.getMake() + " " + request.getModel() + " " + request.getVariant());
            }
        }

        carModelMapper.updateEntityFromRequest(request, carModel);
        CarModel updated = carModelRepository.save(carModel);
        
        log.info("Updated car model ID: {}", id);
        auditService.log(AuditCategory.CAR, updated.getId(), "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), null);
        return carModelMapper.toResponse(updated);
    }

    @Cacheable(cacheNames = "carModels", key = "'id:' + #a0")
    @Override
    @Transactional(readOnly = true)
    public CarModelResponse getCarModelById(Long id) {
        log.debug("Fetching car model ID: {}", id);
        
        CarModel carModel = carModelRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CarModel", "id", id));
        
        return carModelMapper.toResponse(carModel);
    }

    @Cacheable(cacheNames = "carModels", key = "'all:' + #a0 + ':' + #a1")
    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarModelResponse> getAllCarModels(int page, int size) {
        log.debug("Fetching all car models - page: {}, size: {}", page, size);
        
        Pageable pageable = PageRequests.of(page, size, Sort.by("make", "model", "variant"));
        Page<CarModel> carModelsPage = carModelRepository.findAll(pageable);
        
        return buildPageResponse(carModelsPage);
    }

    @CacheEvict(cacheNames = "carModels", allEntries = true)
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCarModel(Long id) {
        log.debug("Deleting car model ID: {}", id);
        
        CarModel carModel = carModelRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CarModel", "id", id));

        if (!carModel.getCars().isEmpty()) {
            throw new BusinessException(
                    "Cannot delete car model with associated vehicles.",
                    "MODEL_HAS_VEHICLES");
        }

        String label = carModel.getMake() + " " + carModel.getModel() + " " + carModel.getVariant();
        carModelRepository.delete(carModel);
        log.info("Deleted car model ID: {}", id);
        auditService.log(AuditCategory.CAR, id, "DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), label);
    }

    @Cacheable(cacheNames = "carModels", key = "'search:' + #a0 + ':' + #a1 + ':' + #a2 + ':' + #a3 + ':' + #a4 + ':' + #a5")
    @Override
    @Transactional(readOnly = true)
    public PageResponse<CarModelResponse> searchCarModels(String make, String model, 
                                                          FuelType fuelType, String bodyType, 
                                                          int page, int size) {
        log.debug("Searching car models with filters");
        
        Pageable pageable = PageRequests.of(page, size, Sort.by("make", "model"));
        Page<CarModel> carModelsPage = carModelRepository.searchCarModels(
                make, model, fuelType, bodyType, pageable);
        
        return buildPageResponse(carModelsPage);
    }

    @Cacheable(cacheNames = "carModels", key = "'makes'")
    @Override
    @Transactional(readOnly = true)
    public List<String> getAllMakes() {
        log.debug("Fetching all makes");
        return new java.util.ArrayList<>(carModelRepository.findDistinctMakes());
    }

    @Cacheable(cacheNames = "carModels", key = "'models:' + #a0")
    @Override
    @Transactional(readOnly = true)
    public List<String> getModelsByMake(String make) {
        log.debug("Fetching models for make: {}", make);
        return new java.util.ArrayList<>(carModelRepository.findDistinctModelsByMake(make));
    }

    @Cacheable(cacheNames = "carModels", key = "'variants:' + #a0 + ':' + #a1")
    @Override
    @Transactional(readOnly = true)
    public List<String> getVariantsByMakeAndModel(String make, String model) {
        log.debug("Fetching variants for make: {}, model: {}", make, model);
        return new java.util.ArrayList<>(carModelRepository.findDistinctVariantsByMakeAndModel(make, model));
    }

    @Override
    @Transactional(readOnly = true)
    public List<FuelType> getAllFuelTypes() {
        return Arrays.asList(FuelType.values());
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getAllBodyTypes() {
        log.debug("Fetching all body types");
        return List.of("Sedan", "SUV", "Hatchback", "Coupe", "Convertible", "Wagon", "Truck", "Van");
    }

    private PageResponse<CarModelResponse> buildPageResponse(Page<CarModel> page) {
        List<CarModelResponse> content = carModelMapper.toResponseList(page.getContent());
        
        return PageResponse.<CarModelResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    /** Returns the Employee proxy for the currently authenticated user, or null for system actions. */
    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails userDetails) {
            return employeeRepository.getReferenceById(userDetails.getId());
        }
        return null;
    }
}
