package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.VehicleType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * What a list row or card needs to show a vehicle, embedded in inquiries, reservations, sales, transactions and
 * events. It never carries the purchase price.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleSummaryResponse {

    private VehicleType type;
    private Long id;
    private String vinNumber;
    private String registrationNumber;
    private String make;
    private String model;
    private String variant;
    private Integer year;
    private String color;
    private BigDecimal sellingPrice;
    /** {@code CarStatus} or {@code MotorcycleStatus} name, depending on {@link #type}. */
    private String status;
    private String primaryImageUrl;
}
