package com.wheelshiftpro.controller;

import com.wheelshiftpro.service.VehicleMovementService;
import com.wheelshiftpro.dto.response.VehicleMovementResponse;
import com.wheelshiftpro.service.AllowedActionsService;
import com.wheelshiftpro.dto.request.action.StatusUpdateRequest;
import com.wheelshiftpro.dto.request.action.MoveVehicleRequest;
import com.wheelshiftpro.dto.response.InventoryStatisticsResponse;
import com.wheelshiftpro.dto.request.CarRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.service.CarService;
import com.wheelshiftpro.validation.OnCreate;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/cars")
@RequiredArgsConstructor
@Tag(name = "Car Management", description = "APIs for managing vehicles in inventory")
public class CarController {

    private final CarService carService;
    private final AllowedActionsService allowedActionsService;
    private final VehicleMovementService vehicleMovementService;

    @PostMapping
    @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "')")
    @Operation(summary = "Create a new car", description = "Adds a new car to the inventory")
    public ResponseEntity<ApiResponse<CarResponse>> createCar(
            @Validated(OnCreate.class) @RequestBody CarRequest request) {
        CarResponse response = carService.createCar(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Car created successfully", response));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "') or @recordAccess.canWrite('CAR', #id)")
    @Operation(summary = "Update a car", description = "Updates an existing car by ID")
    public ResponseEntity<ApiResponse<CarResponse>> updateCar(
            @Parameter(description = "Car ID") @PathVariable Long id,
            @Valid @RequestBody CarRequest request) {
        CarResponse response = carService.updateCar(id, request);
        return ResponseEntity.ok(ApiResponse.success("Car updated successfully", response));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Get car by ID", description = "Retrieves a specific car by its ID")
    public ResponseEntity<ApiResponse<CarResponse>> getCarById(
            @Parameter(description = "Car ID") @PathVariable Long id) {
        CarResponse response = carService.getCarById(id);
        response.setAllowedActions(allowedActionsService.forCar(response));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Get all cars", description = "Retrieves all cars with pagination")
    public ResponseEntity<ApiResponse<PageResponse<CarResponse>>> getAllCars(
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<CarResponse> response = carService.getAllCars(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('" + Perm.CARS_DELETE + "')")
    @Operation(summary = "Delete a car", description = "Deletes a car by ID")
    public ResponseEntity<ApiResponse<Void>> deleteCar(
            @Parameter(description = "Car ID") @PathVariable Long id) {
        carService.deleteCar(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Car deleted successfully", null));
    }

    @GetMapping("/search")
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Search cars", description = "Search cars with multiple filter criteria")
    public ResponseEntity<ApiResponse<PageResponse<CarResponse>>> searchCars(
            @Parameter(description = "VIN filter (case-insensitive, partial match)") @RequestParam(required = false) String vin,
            @Parameter(description = "Car status filter") @RequestParam(required = false) CarStatus status,
            @Parameter(description = "Storage location ID filter") @RequestParam(required = false) Long storageLocationId,
            @Parameter(description = "Brand filter") @RequestParam(required = false) String brand,
            @Parameter(description = "Model filter") @RequestParam(required = false) String model,
            @Parameter(description = "Min year filter") @RequestParam(required = false) Integer minYear,
            @Parameter(description = "Max year filter") @RequestParam(required = false) Integer maxYear,
            @Parameter(description = "Min price filter") @RequestParam(required = false) BigDecimal minPrice,
            @Parameter(description = "Max price filter") @RequestParam(required = false) BigDecimal maxPrice,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<CarResponse> response = carService.searchCars(
                vin, status, storageLocationId, brand, model, minYear, maxYear, minPrice, maxPrice, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/status/{status}")
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Get cars by status", description = "Retrieves all cars with a specific status")
    public ResponseEntity<ApiResponse<PageResponse<CarResponse>>> getCarsByStatus(
            @Parameter(description = "Car status") @PathVariable CarStatus status,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<CarResponse> response = carService.searchCars(null, status, null, null, null, null, null, null, null, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/location/{locationId}")
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Get cars by location", description = "Retrieves all cars at a specific storage location")
    public ResponseEntity<ApiResponse<PageResponse<CarResponse>>> getCarsByLocation(
            @Parameter(description = "Storage Location ID") @PathVariable Long locationId,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<CarResponse> response = carService.searchCars(null, null, locationId, null, null, null, null, null, null, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/{id}/movements")
    @PreAuthorize("hasAuthority('" + Perm.CARS_READ + "')")
    @Operation(summary = "Get car movement history",
               description = "Location moves of the car, newest first (sortable via sort=movedAt,asc)")
    public ResponseEntity<ApiResponse<PageResponse<VehicleMovementResponse>>> getCarMovements(
            @Parameter(description = "Car ID") @PathVariable Long id,
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size (max 100)") @RequestParam(defaultValue = "20") int size) {
        PageResponse<VehicleMovementResponse> response = vehicleMovementService.getCarMovements(id, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/{id}/move")
    @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "')")
    @Operation(summary = "Move car to location", description = "Moves a car to a different storage location")
    public ResponseEntity<ApiResponse<Void>> moveCarToLocation(
            @Parameter(description = "Car ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) MoveVehicleRequest body,
            @Parameter(description = "Deprecated: send {\"locationId\": …} in the JSON body", deprecated = true) @RequestParam(required = false) Long locationId) {
        carService.moveCarToLocation(id,
                ActionParams.require(body, MoveVehicleRequest::getLocationId, locationId, "locationId"));
        return ResponseEntity.ok(ApiResponse.<Void>success("Car moved successfully", null));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('" + Perm.CARS_WRITE + "')")
    @Operation(summary = "Update car status", description = "Updates the status of a car")
    public ResponseEntity<ApiResponse<Void>> updateCarStatus(
            @Parameter(description = "Car ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) StatusUpdateRequest<CarStatus> body,
            @Parameter(description = "Deprecated: send {\"status\": …} in the JSON body", deprecated = true) @RequestParam(required = false) CarStatus status) {
        CarStatus newStatus = ActionParams.require(body, StatusUpdateRequest::getStatus, status, "status");
        carService.updateCarStatus(id, newStatus);
        return ResponseEntity.ok(ApiResponse.<Void>success("Car status updated successfully", null));
    }

    @GetMapping("/statistics")
    @PreAuthorize("hasAuthority('" + Perm.INVENTORY_STATISTICS + "')")
    @Operation(summary = "Get inventory statistics", description = "Retrieves inventory statistics by status")
    public ResponseEntity<ApiResponse<InventoryStatisticsResponse>> getInventoryStatistics() {
        InventoryStatisticsResponse statistics = carService.getInventoryStatistics();
        return ResponseEntity.ok(ApiResponse.success(statistics));
    }

    @GetMapping("/inventory-value")
    @PreAuthorize("hasAuthority('" + Perm.INVENTORY_VALUE + "')")
    @Operation(summary = "Calculate inventory value", description = "Calculates total value of inventory")
    public ResponseEntity<ApiResponse<BigDecimal>> calculateInventoryValue() {
        BigDecimal value = carService.calculateInventoryValue();
        return ResponseEntity.ok(ApiResponse.success(value));
    }
}
