package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.VehicleMovementResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarMovement;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleMovement;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.service.VehicleMovementService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.utils.PageRequests;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VehicleMovementServiceImpl implements VehicleMovementService {

    private static final Sort DEFAULT_SORT = Sort.by("movedAt").descending();

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final CarMovementRepository carMovementRepository;
    private final MotorcycleMovementRepository motorcycleMovementRepository;
    private final DataScopeFilter dataScopeFilter;

    /**
     * Movement history of a car. A location-scoped employee may read it only for a car currently at one of
     * their locations (or one they hold a READ ACL on), as for the car itself: 403 {@code DATA_SCOPE_DENIED}.
     */
    @Override
    public PageResponse<VehicleMovementResponse> getCarMovements(Long carId, int page, int size) {
        Car car = carRepository.findById(carId)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", carId));
        dataScopeFilter.assertLocationAllowed(locationId(car.getStorageLocation()), ResourceType.CAR, carId);
        Pageable pageable = PageRequests.of(page, size, DEFAULT_SORT);
        Page<CarMovement> movements = carMovementRepository.findByCarId(carId, pageable);
        return toPage(movements, m -> build(m.getId(), VehicleType.CAR, carId, m.getFromLocation(),
                m.getToLocation(), m.getMovedAt(), m.getMovedBy(), null));
    }

    /** Movement history of a motorcycle; same scope rule as {@link #getCarMovements}. */
    @Override
    public PageResponse<VehicleMovementResponse> getMotorcycleMovements(Long motorcycleId, int page, int size) {
        Motorcycle motorcycle = motorcycleRepository.findById(motorcycleId)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", motorcycleId));
        // Motorcycles are not an ACL resource type, so there is no per-record exception
        dataScopeFilter.assertLocationAllowed(locationId(motorcycle.getStorageLocation()), null, null);
        Pageable pageable = PageRequests.of(page, size, DEFAULT_SORT);
        Page<MotorcycleMovement> movements = motorcycleMovementRepository.findByMotorcycleId(motorcycleId, pageable);
        return toPage(movements, m -> build(m.getId(), VehicleType.MOTORCYCLE, motorcycleId, m.getFromLocation(),
                m.getToLocation(), m.getMovedAt(), m.getMovedBy(), m.getNotes()));
    }

    private static Long locationId(StorageLocation location) {
        return location != null ? location.getId() : null;
    }

    private static VehicleMovementResponse build(Long id, VehicleType type, Long vehicleId,
                                                 StorageLocation from, StorageLocation to,
                                                 java.time.LocalDateTime movedAt, Employee movedBy, String notes) {
        return VehicleMovementResponse.builder()
                .id(id)
                .vehicleType(type)
                .vehicleId(vehicleId)
                .fromLocationId(from != null ? from.getId() : null)
                .fromLocationName(from != null ? from.getName() : null)
                .toLocationId(to != null ? to.getId() : null)
                .toLocationName(to != null ? to.getName() : null)
                .movedAt(movedAt)
                .movedById(movedBy != null ? movedBy.getId() : null)
                .movedByName(movedBy != null ? movedBy.getName() : null)
                .notes(notes)
                .build();
    }

    private static <T> PageResponse<VehicleMovementResponse> toPage(Page<T> page,
                                                                     Function<T, VehicleMovementResponse> mapper) {
        List<VehicleMovementResponse> content = page.getContent().stream().map(mapper).toList();
        return PageResponse.<VehicleMovementResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .first(page.isFirst())
                .last(page.isLast())
                .build();
    }
}
