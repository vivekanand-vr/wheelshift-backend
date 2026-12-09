package com.wheelshiftpro.scheduler;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * Recipient lookup shared by the schedulers: the ACTIVE employees holding any of the given roles, each once.
 * Inactive and suspended employees never receive scheduled alerts.
 */
final class ActiveRecipients {

    private ActiveRecipients() {
    }

    static List<Employee> withRoles(EmployeeRepository employeeRepository, List<RoleType> roles) {
        List<Employee> recipients = new ArrayList<>();
        for (RoleType role : roles) {
            for (Employee e : employeeRepository.findByRoles_NameAndStatus(role, EmployeeStatus.ACTIVE)) {
                if (recipients.stream().noneMatch(r -> r.getId().equals(e.getId()))) {
                    recipients.add(e);
                }
            }
        }
        return recipients;
    }

    /** True when the employee may receive a scheduled alert. */
    static boolean isActive(Employee employee) {
        return employee != null && employee.getStatus() == EmployeeStatus.ACTIVE;
    }
}
