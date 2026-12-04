package com.wheelshiftpro.service;

import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.VehicleMovementResponse;

/**
 * Read access to vehicle movement history (records are written by the move operations).
 */
public interface VehicleMovementService {

    /**
     * Movement history of a car, newest first by default (sortable via {@code sort}).
     *
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if the car does not exist
     */
    PageResponse<VehicleMovementResponse> getCarMovements(Long carId, int page, int size);

    /**
     * Movement history of a motorcycle, newest first by default (sortable via {@code sort}).
     *
     * @throws com.wheelshiftpro.exception.ResourceNotFoundException if the motorcycle does not exist
     */
    PageResponse<VehicleMovementResponse> getMotorcycleMovements(Long motorcycleId, int page, int size);
}
