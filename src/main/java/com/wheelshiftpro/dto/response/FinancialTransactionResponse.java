package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.TransactionType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * DTO for financial transaction response.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FinancialTransactionResponse {

    private Long id;
    /** The sale this row belongs to (SALE rows created by the sale workflow), else null. */
    private Long saleId;
    private Long carId;
    private String carVin;
    private Long motorcycleId;
    private String motorcycleVin;
    /** Make, model, price, photo … of the linked vehicle; null without one. */
    private VehicleSummaryResponse vehicle;
    private TransactionType transactionType;
    private BigDecimal amount;
    private com.wheelshiftpro.enums.PaymentMethod paymentMethod;
    private LocalDateTime transactionDate;
    private String description;
    private String vendorName;
    private String receiptUrl;
    private List<String> transactionFileIds;
    private List<String> transactionFileUrls;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * Actions the current employee may perform on this record (detail endpoint only; omitted in
     * lists). See {@code AllowedActionsService} for the vocabulary.
     */
    private List<String> allowedActions;
}
