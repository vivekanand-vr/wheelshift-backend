package com.wheelshiftpro.dto.request.action;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of {@code POST /reservations/{id}/convert-to-sale}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConvertToSaleRequest {

    /** Salesperson credited with the sale; defaults to the authenticated employee. */
    private Long employeeId;
}
