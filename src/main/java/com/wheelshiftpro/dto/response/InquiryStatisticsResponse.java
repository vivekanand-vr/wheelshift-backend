package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Inquiry statistics ({@code GET /api/v1/inquiries/statistics}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InquiryStatisticsResponse {
    private long totalInquiries;
    /** Count per InquiryStatus name. */
    private Map<String, Long> statusCounts;
}
