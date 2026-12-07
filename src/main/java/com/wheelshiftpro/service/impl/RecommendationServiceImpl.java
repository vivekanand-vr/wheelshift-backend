package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.client.AIServiceClient;
import com.wheelshiftpro.dto.ai.SimilarVehicleDto;
import com.wheelshiftpro.dto.ai.SimilarVehiclesResponseDto;
import com.wheelshiftpro.dto.response.SimilarCarDto;
import com.wheelshiftpro.dto.response.SimilarCarsResponse;
import com.wheelshiftpro.dto.response.SimilarMotorcycleDto;
import com.wheelshiftpro.dto.response.SimilarMotorcyclesResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.service.RecommendationService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.FileUrlBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecommendationServiceImpl implements RecommendationService {

    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final AIServiceClient aiServiceClient;
    private final DataScopeFilter dataScopeFilter;

    /**
     * 403 {@code DATA_SCOPE_DENIED} when the source car is outside the caller's location scope; suggested cars
     * outside the scope are left out of the result.
     */
    @Override
    @Transactional(readOnly = true)
    public SimilarCarsResponse getSimilarCars(Long carId, int limit) {
        Car source = carRepository.findById(carId)
                .orElseThrow(() -> new ResourceNotFoundException("Car", "id", carId));
        dataScopeFilter.assertLocationAllowed(locationId(source.getStorageLocation()), ResourceType.CAR, carId);

        Optional<SimilarVehiclesResponseDto> aiResult =
                aiServiceClient.getSimilarVehicles(carId, "car", limit);

        if (aiResult.isEmpty() || aiResult.get().suggestions() == null || aiResult.get().suggestions().isEmpty()) {
            return SimilarCarsResponse.builder()
                    .sourceCarId(carId)
                    .similarCars(Collections.emptyList())
                    .similaritiesAvailable(false)
                    .method(null)
                    .build();
        }

        SimilarVehiclesResponseDto aiResponse = aiResult.get();
        List<Long> suggestedIds = aiResponse.suggestions().stream()
                .map(SimilarVehicleDto::vehicleId)
                .collect(Collectors.toList());

        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        Map<Long, Car> carsById = carRepository.findAllById(suggestedIds).stream()
                .filter(car -> scope.map(s -> s.allowsVehicle(car, null)).orElse(true))
                .collect(Collectors.toMap(Car::getId, Function.identity()));

        Map<Long, SimilarVehicleDto> scoreMap = aiResponse.suggestions().stream()
                .collect(Collectors.toMap(SimilarVehicleDto::vehicleId, Function.identity()));

        List<SimilarCarDto> enriched = suggestedIds.stream()
                .filter(carsById::containsKey)
                .map(id -> {
                    Car car = carsById.get(id);
                    SimilarVehicleDto aiItem = scoreMap.get(id);
                    return SimilarCarDto.builder()
                            .id(car.getId())
                            .make(car.getCarModel().getMake())
                            .model(car.getCarModel().getModel())
                            .variant(car.getCarModel().getVariant())
                            .year(car.getYear())
                            .color(car.getColor())
                            .mileageKm(car.getMileageKm())
                            .sellingPrice(car.getSellingPrice())
                            .status(car.getStatus())
                            .storageLocationName(
                                    car.getStorageLocation() != null ? car.getStorageLocation().getName() : null)
                            .primaryImageUrl(FileUrlBuilder.buildFileUrl(car.getPrimaryImageId()))
                            .score(aiItem.score())
                            .reason(aiItem.reason())
                            .build();
                })
                .collect(Collectors.toList());

        return SimilarCarsResponse.builder()
                .sourceCarId(carId)
                .similarCars(enriched)
                .similaritiesAvailable(true)
                .method(aiResponse.method())
                .build();
    }

    /** Same scope rules as {@link #getSimilarCars}. */
    @Override
    @Transactional(readOnly = true)
    public SimilarMotorcyclesResponse getSimilarMotorcycles(Long motorcycleId, int limit) {
        Motorcycle source = motorcycleRepository.findById(motorcycleId)
                .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", motorcycleId));
        // Motorcycles are not an ACL resource type, so there is no per-record exception
        dataScopeFilter.assertLocationAllowed(locationId(source.getStorageLocation()), null, null);

        Optional<SimilarVehiclesResponseDto> aiResult =
                aiServiceClient.getSimilarVehicles(motorcycleId, "motorcycle", limit);

        if (aiResult.isEmpty() || aiResult.get().suggestions() == null || aiResult.get().suggestions().isEmpty()) {
            return SimilarMotorcyclesResponse.builder()
                    .sourceMotorcycleId(motorcycleId)
                    .similarMotorcycles(Collections.emptyList())
                    .similaritiesAvailable(false)
                    .method(null)
                    .build();
        }

        SimilarVehiclesResponseDto aiResponse = aiResult.get();
        List<Long> suggestedIds = aiResponse.suggestions().stream()
                .map(SimilarVehicleDto::vehicleId)
                .collect(Collectors.toList());

        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        Map<Long, Motorcycle> motorcyclesById = motorcycleRepository.findAllById(suggestedIds).stream()
                .filter(motorcycle -> scope.map(s -> s.allowsVehicle(null, motorcycle)).orElse(true))
                .collect(Collectors.toMap(Motorcycle::getId, Function.identity()));

        Map<Long, SimilarVehicleDto> scoreMap = aiResponse.suggestions().stream()
                .collect(Collectors.toMap(SimilarVehicleDto::vehicleId, Function.identity()));

        List<SimilarMotorcycleDto> enriched = suggestedIds.stream()
                .filter(motorcyclesById::containsKey)
                .map(id -> {
                    Motorcycle motorcycle = motorcyclesById.get(id);
                    SimilarVehicleDto aiItem = scoreMap.get(id);
                    return SimilarMotorcycleDto.builder()
                            .id(motorcycle.getId())
                            .make(motorcycle.getMotorcycleModel().getMake())
                            .model(motorcycle.getMotorcycleModel().getModel())
                            .variant(motorcycle.getMotorcycleModel().getVariant())
                            .year(motorcycle.getManufactureYear())
                            .color(motorcycle.getColor())
                            .mileageKm(motorcycle.getMileageKm())
                            .sellingPrice(motorcycle.getSellingPrice())
                            .status(motorcycle.getStatus())
                            .storageLocationName(
                                    motorcycle.getStorageLocation() != null
                                            ? motorcycle.getStorageLocation().getName()
                                            : null)
                            .primaryImageUrl(FileUrlBuilder.buildFileUrl(motorcycle.getPrimaryImageId()))
                            .score(aiItem.score())
                            .reason(aiItem.reason())
                            .build();
                })
                .collect(Collectors.toList());

        return SimilarMotorcyclesResponse.builder()
                .sourceMotorcycleId(motorcycleId)
                .similarMotorcycles(enriched)
                .similaritiesAvailable(true)
                .method(aiResponse.method())
                .build();
    }

    private static Long locationId(StorageLocation location) {
        return location != null ? location.getId() : null;
    }
}
