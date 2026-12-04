package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Car inventory statistics ({@code GET /api/v1/cars/statistics}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryStatisticsResponse {
    private long totalCars;
    private long availableCars;
    private long reservedCars;
    private long soldCars;
    private long maintenanceCars;
    /** Count per CarStatus name (every status present, zero when none). */
    private Map<String, Long> byStatus;
}
