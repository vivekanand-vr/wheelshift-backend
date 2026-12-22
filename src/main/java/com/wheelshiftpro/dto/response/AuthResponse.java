package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;

/**
 * DTO for authentication response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthResponse {

    private Long employeeId;
    private String email;
    private String name;
    private String position;
    private EmployeeStatus status;
    private Set<RoleType> roles;

    /**
     * Effective permissions: role permissions plus custom employee permissions.
     */
    private Set<String> permissions;

    /**
     * Data scopes restricting which records the employee can see.
     */
    private List<DataScopeResponse> dataScopes;

    /**
     * Expiry instant of the access token (UTC).
     */
    private Instant tokenExpiresAt;

    private String message;

    /**
     * JWT access token
     */
    private String accessToken;
    private String tokenType;

    /**
     * Only with {@code rememberMe}: exchange it at {@code POST /auth/refresh} for a new session. Works once; keep the
     * one from the latest response, in the phone's secure storage.
     */
    private String refreshToken;
    private Instant refreshTokenExpiresAt;
}
