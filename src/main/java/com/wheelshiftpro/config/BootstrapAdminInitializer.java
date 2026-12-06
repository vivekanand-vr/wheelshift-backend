package com.wheelshiftpro.config;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.service.AuditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.Locale;

/**
 * Creates the first SUPER_ADMIN of an installation from environment variables.
 *
 * <p>Runs at startup and does nothing while at least one ACTIVE SUPER_ADMIN exists. Otherwise, when
 * {@code BOOTSTRAP_ADMIN_EMAIL} and {@code BOOTSTRAP_ADMIN_PASSWORD} are set, it creates that employee as an
 * ACTIVE SUPER_ADMIN (or, when an employee with that email already exists, sets the new password, reactivates
 * it, grants SUPER_ADMIN and revokes its old tokens). Remove the variables after the first start.
 *
 * <p>Without the variables it only logs a warning: on a new production database the demo accounts are
 * disabled ({@link DemoAccountsFlywayCallback}), so nobody can log in until an administrator is bootstrapped.
 */
@Component
@Slf4j
public class BootstrapAdminInitializer implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 12;

    private final EmployeeRepository employeeRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String email;
    private final String password;
    private final String name;

    public BootstrapAdminInitializer(EmployeeRepository employeeRepository,
                                     RoleRepository roleRepository,
                                     PasswordEncoder passwordEncoder,
                                     AuditService auditService,
                                     @Value("${wheelshift.bootstrap-admin.email:}") String email,
                                     @Value("${wheelshift.bootstrap-admin.password:}") String password,
                                     @Value("${wheelshift.bootstrap-admin.name:Administrator}") String name) {
        this.employeeRepository = employeeRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.email = email;
        this.password = password;
        this.name = name;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) {
        if (employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE) > 0) {
            if (StringUtils.hasText(email)) {
                log.info("BOOTSTRAP_ADMIN_EMAIL is set but an active SUPER_ADMIN already exists; nothing to do. "
                        + "Remove the BOOTSTRAP_ADMIN_* variables.");
            }
            return;
        }
        if (!StringUtils.hasText(email) || !StringUtils.hasText(password)) {
            log.warn("No active SUPER_ADMIN exists, so nobody can administer this installation. Set "
                    + "BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD (at least {} characters) and restart "
                    + "to create one.", MIN_PASSWORD_LENGTH);
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH
                    + " characters long");
        }

        Role superAdmin = roleRepository.findByName(RoleType.SUPER_ADMIN)
                .orElseThrow(() -> new IllegalStateException("The SUPER_ADMIN role is missing from the database"));
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        Employee admin = employeeRepository.findByEmail(normalizedEmail).orElse(null);
        boolean created = admin == null;
        if (created) {
            admin = Employee.builder()
                    .name(name)
                    .email(normalizedEmail)
                    .position("Super Administrator")
                    .joinDate(LocalDate.now())
                    .build();
        } else {
            admin.revokeTokens();
        }
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setStatus(EmployeeStatus.ACTIVE);
        if (admin.getRoles().stream().noneMatch(r -> r.getName() == RoleType.SUPER_ADMIN)) {
            admin.addRole(superAdmin);
        }
        Employee saved = employeeRepository.save(admin);

        auditService.log(AuditCategory.EMPLOYEE, saved.getId(), "BOOTSTRAP_SUPER_ADMIN", AuditLevel.CRITICAL,
                null, (created ? "Created" : "Promoted and reactivated") + " SUPER_ADMIN " + normalizedEmail
                        + " from BOOTSTRAP_ADMIN_* environment variables");
        log.warn("{} SUPER_ADMIN {} from BOOTSTRAP_ADMIN_* environment variables. Remove the variables now.",
                created ? "Created" : "Promoted and reactivated", normalizedEmail);
    }
}
