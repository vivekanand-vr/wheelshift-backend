package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.ClientStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lightweight client entry for pickers (inquiry / reservation / sale forms).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientLookupResponse {
    private Long id;
    private String name;
    private String email;
    private String phone;
    private ClientStatus status;
}
