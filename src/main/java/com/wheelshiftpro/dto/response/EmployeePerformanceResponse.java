package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Sales performance of one employee, optionally within a date range.
 * Used by {@code GET /api/v1/employees/{id}/performance} and
 * {@code GET /api/v1/sales/employee/{employeeId}/performance}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmployeePerformanceResponse {
    private Long employeeId;
    private String employeeName;
    private String position;
    /** Inclusive start of the range; null = from the beginning. */
    private LocalDate startDate;
    /** Inclusive end of the range; null = up to now. */
    private LocalDate endDate;
    private long totalSales;
    private BigDecimal totalRevenue;
    private BigDecimal totalCommission;
    private BigDecimal averageSalePrice;
}
