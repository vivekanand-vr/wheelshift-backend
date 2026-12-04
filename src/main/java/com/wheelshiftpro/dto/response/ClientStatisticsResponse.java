package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Client statistics ({@code GET /api/v1/clients/statistics}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientStatisticsResponse {
    private long totalClients;
    private long activeClients;
    private long inactiveClients;
}
