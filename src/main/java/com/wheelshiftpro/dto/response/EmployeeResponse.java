package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.rbac.RoleType;
import java.util.List;
import com.wheelshiftpro.enums.EmployeeStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * DTO for employee response.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmployeeResponse {

    private Long id;
    private String name;
    private String email;
    private String phone;
    private String profileImageId;
    private String profileImageUrl;
    private String position;
    private String department;
    private LocalDate joinDate;
    private EmployeeStatus status;
    /** Highest role first; empty for an employee without roles. */
    private List<RoleType> roles;
    private LocalDateTime lastLogin;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
