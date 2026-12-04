package com.wheelshiftpro.dto.request.action;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Body of {@code POST /inquiries/{id}/convert-to-reservation}.
 * The vehicle (car or motorcycle) is taken from the inquiry.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConvertInquiryToReservationRequest {

    @NotNull(message = "Deposit amount is required")
    @DecimalMin(value = "0.0", inclusive = false, message = "Deposit amount must be greater than 0")
    private BigDecimal depositAmount;

    /** Reservation expiry; defaults to 7 days from now. */
    @Future(message = "Expiry date must be in the future")
    private LocalDateTime expiryDate;

    /** Optional notes; defaults to "Converted from inquiry ID: {id}". */
    @Size(max = 1000, message = "Notes must not exceed 1000 characters")
    private String notes;
}
