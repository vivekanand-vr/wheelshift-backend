package com.wheelshiftpro.dto.request.action;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of {@code PUT /reservations/{id}/deposit-status}, e.g. {@code {"depositPaid": true}}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DepositStatusRequest {

    @NotNull(message = "depositPaid is required")
    private Boolean depositPaid;
}
