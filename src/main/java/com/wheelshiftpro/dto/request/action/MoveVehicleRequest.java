package com.wheelshiftpro.dto.request.action;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of {@code POST /cars/{id}/move} and {@code POST /motorcycles/{id}/move}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MoveVehicleRequest {

    @NotNull(message = "Target location ID is required")
    private Long locationId;
}
