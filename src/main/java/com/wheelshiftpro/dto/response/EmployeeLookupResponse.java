package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

/**
 * Lightweight employee entry for pickers ("Assign to…"), available to any authenticated user.
 * Deliberately excludes contact details and other personal data.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmployeeLookupResponse {
    private Long id;
    private String name;
    private String position;
    private EmployeeStatus status;
    private Set<RoleType> roles;
}
