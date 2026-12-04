package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * Financial summary for a date range ({@code GET /api/v1/financial-transactions/summary}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinancialSummaryResponse {
    private LocalDate startDate;
    private LocalDate endDate;
    /** Total amount per TransactionType name (every type present, zero when none). */
    private Map<String, BigDecimal> totalsByType;
    /**
     * Sale revenue per PaymentMethod name for sales in the range (every method present, zero when
     * none). Payment method is recorded on sales, not on ledger transactions.
     */
    private Map<String, BigDecimal> salesByPaymentMethod;
    /** Number of ledger transactions in the range. */
    private long transactionCount;
}
