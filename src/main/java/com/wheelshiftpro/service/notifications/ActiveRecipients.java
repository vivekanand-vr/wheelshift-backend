package com.wheelshiftpro.service.notifications;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * Recipient lookup shared by the schedulers and the business services: the ACTIVE employees holding any of the
 * given roles, each once. Inactive and suspended employees never receive notifications.
 */
public final class ActiveRecipients {

    private ActiveRecipients() {
    }

    public static List<Employee> withRoles(EmployeeRepository employeeRepository, List<RoleType> roles) {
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

    /** True when the employee may receive a notification. */
    public static boolean isActive(Employee employee) {
        return employee != null && employee.getStatus() == EmployeeStatus.ACTIVE;
    }

    /** The ids of the ACTIVE employees holding any of {@code roles}. */
    public static List<Long> idsWithRoles(EmployeeRepository employeeRepository, RoleType... roles) {
        return withRoles(employeeRepository, List.of(roles)).stream().map(Employee::getId).toList();
    }
}
