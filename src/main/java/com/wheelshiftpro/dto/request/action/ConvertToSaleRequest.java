package com.wheelshiftpro.dto.request.action;

import com.wheelshiftpro.enums.PaymentMethod;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;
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

    /** The agreed price; defaults to the vehicle's listed selling price. */
    @DecimalMin(value = "0.0", inclusive = false, message = "Sale price must be greater than 0")
    private BigDecimal salePrice;

    /** Commission in percent of the sale price; defaults to 5. */
    @DecimalMin(value = "0.0", message = "Commission rate cannot be negative")
    @DecimalMax(value = "100.0", message = "Commission rate cannot exceed 100")
    private BigDecimal commissionRate;

    /** How the client pays; may be left out. */
    private PaymentMethod paymentMethod;
}
