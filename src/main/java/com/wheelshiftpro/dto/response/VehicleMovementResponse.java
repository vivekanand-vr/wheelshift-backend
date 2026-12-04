package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.VehicleType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * One entry of a vehicle's movement history
 * ({@code GET /api/v1/cars/{id}/movements}, {@code GET /api/v1/motorcycles/{id}/movements}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleMovementResponse {
    private Long id;
    private VehicleType vehicleType;
    private Long vehicleId;
    /** Null for the first placement of a vehicle. */
    private Long fromLocationId;
    private String fromLocationName;
    private Long toLocationId;
    private String toLocationName;
    private LocalDateTime movedAt;
    /** Null when the move was performed by the system. */
    private Long movedById;
    private String movedByName;
    /** Motorcycles only. */
    private String notes;
}
