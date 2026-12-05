package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.service.AuthorizationService;
import com.wheelshiftpro.service.rbac.ResourceACLService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * ACL checks for {@code RecordAccess}. SUPER_ADMIN passes every check.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthorizationServiceImpl implements AuthorizationService {

    private final EmployeeRepository employeeRepository;
    private final ResourceACLService aclService;

    @Override
    public boolean isSuperAdmin(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found with ID: " + employeeId));
        return employee.getRoles().stream().anyMatch(role -> role.getName() == RoleType.SUPER_ADMIN);
    }

    @Override
    public boolean hasResourceAccess(Long employeeId, ResourceType resourceType, Long resourceId, AccessLevel minAccess) {
        log.debug("Checking resource access for employee {} to {}:{} with min access {}",
                employeeId, resourceType, resourceId, minAccess);
        if (isSuperAdmin(employeeId)) {
            return true;
        }
        return aclService.hasACLAccess(resourceType, resourceId, employeeId, minAccess);
    }
}
