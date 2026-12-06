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
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.HashSet;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Production hardening from issue 002: no demo accounts outside dev, no {@code flyway clean}, no default JWT
 * secret, and a documented way to create the first administrator.
 */
@DisplayName("Production safety (issue 002)")
class ProductionSafetyTest {

    private static Properties load(String file) throws Exception {
        return PropertiesLoaderUtils.loadProperties(new ClassPathResource(file));
    }

    @Nested
    @DisplayName("configuration")
    class Configuration {

        @Test
        @DisplayName("flyway clean is disabled in the base and prod config, and only re-enabled for tests")
        void cleanDisabled() throws Exception {
            assertThat(load("application.properties").getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
            assertThat(load("application-prod.properties").getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
            assertThat(load("application-dev.properties").getProperty("spring.flyway.clean-disabled")).isNull();
            assertThat(load("application-test.properties").getProperty("spring.flyway.clean-disabled")).isEqualTo("false");
        }

        @Test
        @DisplayName("demo accounts are enabled only by the dev profile")
        void demoAccountsDevOnly() throws Exception {
            assertThat(load("application.properties").getProperty("wheelshift.demo-accounts.enabled")).isEqualTo("false");
            assertThat(load("application-prod.properties").getProperty("wheelshift.demo-accounts.enabled")).isEqualTo("false");
            assertThat(load("application-dev.properties").getProperty("wheelshift.demo-accounts.enabled")).isEqualTo("true");
        }

        @Test
        @DisplayName("prod has no JWT secret default")
        void prodRequiresJwtSecret() throws Exception {
            assertThat(load("application-prod.properties").getProperty("jwt.secret")).isEqualTo("${JWT_SECRET}");
        }
    }

    @Nested
    @DisplayName("DemoAccountsFlywayCallback")
    class DemoAccounts {

        @Test
        @DisplayName("runs after migrate unless demo accounts are enabled")
        void supports() {
            Context context = mock(Context.class);
            assertThat(new DemoAccountsFlywayCallback(false).supports(Event.AFTER_MIGRATE, context)).isTrue();
            assertThat(new DemoAccountsFlywayCallback(false).supports(Event.BEFORE_MIGRATE, context)).isFalse();
            assertThat(new DemoAccountsFlywayCallback(true).supports(Event.AFTER_MIGRATE, context)).isFalse();
        }

        @Test
        @DisplayName("disables only the six demo emails, and only while they still have the demo password")
        void disablesDemoAccounts() throws Exception {
            Connection connection = mock(Connection.class);
            PreparedStatement statement = mock(PreparedStatement.class);
            when(connection.prepareStatement(DemoAccountsFlywayCallback.DISABLE_SQL)).thenReturn(statement);
            when(statement.executeUpdate()).thenReturn(6);

            assertThat(DemoAccountsFlywayCallback.disableDemoAccounts(connection)).isEqualTo(6);

            assertThat(DemoAccountsFlywayCallback.DISABLE_SQL)
                    .contains("status = 'INACTIVE'", "token_version = token_version + 1", "WHERE password_hash = ?");
            verify(statement).setString(1, DemoAccountsFlywayCallback.DISABLED_PASSWORD_HASH);
            verify(statement).setString(2, DemoAccountsFlywayCallback.DEMO_PASSWORD_HASH);
            verify(statement).setString(3, "superadmin@wheelshift.com");
            verify(statement).setString(8, "store@wheelshift.com");
        }

        @Test
        @DisplayName("the replacement hash can never match a password")
        void disabledHashMatchesNothing() {
            org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder =
                    new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
            assertThat(encoder.matches("admin123", DemoAccountsFlywayCallback.DEMO_PASSWORD_HASH)).isTrue();
            assertThat(encoder.matches("admin123", DemoAccountsFlywayCallback.DISABLED_PASSWORD_HASH)).isFalse();
            assertThat(encoder.matches("", DemoAccountsFlywayCallback.DISABLED_PASSWORD_HASH)).isFalse();
        }
    }

    @Nested
    @DisplayName("JwtSecretGuard")
    class SecretGuard {

        private static final String DEFAULT = "4db30fb122f51e32a6e0d34d10905cef_CHANGE_IN_PRODUCTION";
        private static final String STRONG = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";

        @Test
        @DisplayName("default secret: refused without profile or under prod, allowed for dev and test")
        void defaultSecret() {
            assertThatThrownBy(() -> JwtSecretGuard.check(DEFAULT, new String[]{}))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
            assertThatThrownBy(() -> JwtSecretGuard.check(DEFAULT, new String[]{"prod"}))
                    .isInstanceOf(IllegalStateException.class);
            assertThatCode(() -> JwtSecretGuard.check(DEFAULT, new String[]{"dev"})).doesNotThrowAnyException();
            assertThatCode(() -> JwtSecretGuard.check(DEFAULT, new String[]{"test"})).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("a real secret passes everywhere; one under 32 bytes fails everywhere")
        void secretStrength() {
            assertThatCode(() -> JwtSecretGuard.check(STRONG, new String[]{"prod"})).doesNotThrowAnyException();
            assertThatThrownBy(() -> JwtSecretGuard.check("short-secret", new String[]{"dev"}))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
            assertThatThrownBy(() -> JwtSecretGuard.check(null, new String[]{"prod"}))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("BootstrapAdminInitializer")
    class BootstrapAdmin {

        @Mock EmployeeRepository employeeRepository;
        @Mock RoleRepository roleRepository;
        @Mock PasswordEncoder passwordEncoder;
        @Mock AuditService auditService;

        private BootstrapAdminInitializer initializer(String email, String password) {
            return new BootstrapAdminInitializer(employeeRepository, roleRepository, passwordEncoder, auditService,
                    email, password, "Owner");
        }

        private Role superAdminRole() {
            Role role = Role.builder().name(RoleType.SUPER_ADMIN).build();
            role.setEmployees(new HashSet<>());
            return role;
        }

        @Test
        @DisplayName("does nothing while an active SUPER_ADMIN exists")
        void noopWhenAdminExists() {
            when(employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(1L);

            initializer("owner@dealer.com", "a-long-password-123").run(null);

            verify(employeeRepository, never()).save(any());
        }

        @Test
        @DisplayName("no active SUPER_ADMIN and no variables → only a warning")
        void warnsWithoutVariables() {
            when(employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(0L);

            initializer("", "").run(null);

            verify(employeeRepository, never()).save(any());
        }

        @Test
        @DisplayName("creates an ACTIVE SUPER_ADMIN with a hashed password and a CRITICAL audit entry")
        void createsAdmin() {
            when(employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(0L);
            when(roleRepository.findByName(RoleType.SUPER_ADMIN)).thenReturn(Optional.of(superAdminRole()));
            when(employeeRepository.findByEmail("owner@dealer.com")).thenReturn(Optional.empty());
            when(passwordEncoder.encode("a-long-password-123")).thenReturn("hashed");
            when(employeeRepository.save(any(Employee.class))).thenAnswer(invocation -> invocation.getArgument(0));

            initializer(" Owner@Dealer.com ", "a-long-password-123").run(null);

            ArgumentCaptor<Employee> saved = ArgumentCaptor.forClass(Employee.class);
            verify(employeeRepository).save(saved.capture());
            Employee admin = saved.getValue();
            assertThat(admin.getEmail()).isEqualTo("owner@dealer.com");
            assertThat(admin.getPasswordHash()).isEqualTo("hashed");
            assertThat(admin.getStatus()).isEqualTo(EmployeeStatus.ACTIVE);
            assertThat(admin.getRoles()).extracting(Role::getName).containsExactly(RoleType.SUPER_ADMIN);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), any(), eq("BOOTSTRAP_SUPER_ADMIN"),
                    eq(AuditLevel.CRITICAL), isNull(), anyString());
        }

        @Test
        @DisplayName("an existing (e.g. disabled demo) account is reactivated, re-passworded and its tokens revoked")
        void promotesExisting() {
            Employee existing = Employee.builder().email("superadmin@wheelshift.com").passwordHash("!demo-account-disabled")
                    .status(EmployeeStatus.INACTIVE).roles(new HashSet<>()).build();
            when(employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(0L);
            when(roleRepository.findByName(RoleType.SUPER_ADMIN)).thenReturn(Optional.of(superAdminRole()));
            when(employeeRepository.findByEmail("superadmin@wheelshift.com")).thenReturn(Optional.of(existing));
            when(passwordEncoder.encode(anyString())).thenReturn("new-hash");
            when(employeeRepository.save(existing)).thenReturn(existing);

            initializer("superadmin@wheelshift.com", "a-long-password-123").run(null);

            assertThat(existing.getStatus()).isEqualTo(EmployeeStatus.ACTIVE);
            assertThat(existing.getPasswordHash()).isEqualTo("new-hash");
            assertThat(existing.getTokenVersion()).isEqualTo(1);
        }

        @Test
        @DisplayName("a bootstrap password under 12 characters stops startup")
        void shortPasswordRejected() {
            when(employeeRepository.countByRoleAndStatus(RoleType.SUPER_ADMIN, EmployeeStatus.ACTIVE)).thenReturn(0L);

            assertThatThrownBy(() -> initializer("owner@dealer.com", "short").run(null))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("12");
            verify(employeeRepository, never()).save(any());
        }
    }
}
