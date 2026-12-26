package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.dto.request.UpdateMyProfileRequest;
import com.wheelshiftpro.dto.request.ChangePasswordRequest;
import com.wheelshiftpro.dto.request.LoginRequest;
import com.wheelshiftpro.dto.response.AuthResponse;
import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.exception.AccountInactiveException;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.exception.TooManyLoginAttemptsException;
import com.wheelshiftpro.service.LoginAttemptService;
import com.wheelshiftpro.security.JwtTokenProvider;
import com.wheelshiftpro.service.EmployeeService;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.PermissionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    private static final String EMAIL = "priya@wheelshift.com";
    private static final String PASSWORD = "secret";
    private static final String TOKEN = "jwt-token";
    private static final String IP = "203.0.113.7";

    @Mock AuthenticationManager authenticationManager;
    @Mock JwtTokenProvider jwtTokenProvider;
    @Mock EmployeeService employeeService;
    @Mock PermissionService permissionService;
    @Mock DataScopeService dataScopeService;
    @Mock PasswordEncoder passwordEncoder;
    @Mock EmployeeRepository employeeRepository;
    @Mock AuditService auditService;
    @Mock LoginAttemptService loginAttemptService;
    @Mock com.wheelshiftpro.service.RefreshTokenService refreshTokenService;
    @Mock com.wheelshiftpro.service.notifications.PushDeviceService pushDeviceService;

    @InjectMocks AuthServiceImpl authService;

    private Employee employee(EmployeeStatus status) {
        Role sales = Role.builder().name(RoleType.SALES).build();
        Employee e = Employee.builder()
                .email(EMAIL)
                .name("Priya Nair")
                .position("Sales Executive")
                .passwordHash("hashed")
                .status(status)
                .roles(new HashSet<>(Set.of(sales)))
                .build();
        e.setId(12L);
        return e;
    }

    private LoginRequest request() {
        return LoginRequest.builder().email(EMAIL).password(PASSWORD).build();
    }

    @Nested
    @DisplayName("login")
    class Login {

        @Test
        @DisplayName("success → token, effective permissions (role + custom), scopes and expiry")
        void success() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            Authentication auth = new UsernamePasswordAuthenticationToken(EMAIL, null);
            Date expiry = new Date(System.currentTimeMillis() + 3_600_000);
            DataScopeResponse scope = DataScopeResponse.builder()
                    .id(1L).scopeType(ScopeType.LOCATION).scopeValue("3").effect(ScopeEffect.INCLUDE).build();

            when(authenticationManager.authenticate(any())).thenReturn(auth);
            when(jwtTokenProvider.generateToken(auth)).thenReturn(TOKEN);
            when(jwtTokenProvider.getExpirationFromToken(TOKEN)).thenReturn(expiry);
            when(employeeService.findByEmail(EMAIL)).thenReturn(Optional.of(emp));
            when(permissionService.getEmployeePermissions(12L))
                    .thenReturn(Set.of("inquiries:read", "reports:export")); // reports:export = custom permission
            when(dataScopeService.getScopesByEmployeeId(12L)).thenReturn(Set.of(scope));

            AuthResponse response = authService.login(request(), IP);

            assertThat(response.getAccessToken()).isEqualTo(TOKEN);
            assertThat(response.getTokenType()).isEqualTo("Bearer");
            assertThat(response.getEmployeeId()).isEqualTo(12L);
            assertThat(response.getPosition()).isEqualTo("Sales Executive");
            assertThat(response.getStatus()).isEqualTo(EmployeeStatus.ACTIVE);
            assertThat(response.getRoles()).containsExactly(RoleType.SALES);
            assertThat(response.getPermissions()).containsExactlyInAnyOrder("inquiries:read", "reports:export");
            assertThat(response.getDataScopes()).containsExactly(scope);
            assertThat(response.getTokenExpiresAt()).isEqualTo(expiry.toInstant());
            verify(loginAttemptService).checkAllowed(EMAIL, IP);
            verify(loginAttemptService).recordSuccess(EMAIL);
            verify(loginAttemptService, never()).recordFailure(any(), any());
            verify(employeeRepository).markLogin(eq(12L), any(LocalDateTime.class));
        }

        @Test
        @DisplayName("wrong password or unknown email → BadCredentialsException with a generic message")
        void badCredentials() {
            when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

            assertThatThrownBy(() -> authService.login(request(), IP))
                    .isInstanceOf(BadCredentialsException.class)
                    .hasMessage(AuthServiceImpl.INVALID_CREDENTIALS);
            verify(jwtTokenProvider, never()).generateToken(any());
            verify(loginAttemptService).recordFailure(EMAIL, IP);
            verify(loginAttemptService, never()).recordSuccess(any());
        }

        @Test
        @DisplayName("rate limit reached → TooManyLoginAttemptsException before the password is checked")
        void throttled() {
            doThrow(new TooManyLoginAttemptsException("slow down", 120))
                    .when(loginAttemptService).checkAllowed(EMAIL, IP);

            assertThatThrownBy(() -> authService.login(request(), IP))
                    .isInstanceOf(TooManyLoginAttemptsException.class)
                    .hasFieldOrPropertyWithValue("retryAfterSeconds", 120L);
            verify(authenticationManager, never()).authenticate(any());
            verify(loginAttemptService, never()).recordFailure(any(), any());
        }

        @Test
        @DisplayName("inactive account + correct password → AccountInactiveException")
        void inactiveAccount_correctPassword() {
            when(authenticationManager.authenticate(any())).thenThrow(new DisabledException("disabled"));
            when(employeeService.findByEmail(EMAIL)).thenReturn(Optional.of(employee(EmployeeStatus.SUSPENDED)));
            when(passwordEncoder.matches(PASSWORD, "hashed")).thenReturn(true);

            assertThatThrownBy(() -> authService.login(request(), IP))
                    .isInstanceOf(AccountInactiveException.class)
                    .hasMessageContaining("suspended");
            // the password was right: not counted as a guessing attempt
            verify(loginAttemptService, never()).recordFailure(any(), any());
        }

        @Test
        @DisplayName("inactive account + wrong password → BadCredentialsException (status not revealed)")
        void inactiveAccount_wrongPassword() {
            when(authenticationManager.authenticate(any())).thenThrow(new DisabledException("disabled"));
            when(employeeService.findByEmail(EMAIL)).thenReturn(Optional.of(employee(EmployeeStatus.INACTIVE)));
            when(passwordEncoder.matches(PASSWORD, "hashed")).thenReturn(false);

            assertThatThrownBy(() -> authService.login(request(), IP))
                    .isInstanceOf(BadCredentialsException.class)
                    .hasMessage(AuthServiceImpl.INVALID_CREDENTIALS);
            verify(loginAttemptService).recordFailure(EMAIL, IP);
        }
    }

    @Nested
    @DisplayName("getSession")
    class GetSession {

        @Test
        @DisplayName("unknown employee → SessionExpiredException")
        void unknownEmployee() {
            when(employeeService.findByEmail(EMAIL)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> authService.getSession(EMAIL, TOKEN))
                    .isInstanceOf(SessionExpiredException.class);
        }

        @Test
        @DisplayName("no token → session built without expiry")
        void noToken() {
            when(employeeService.findByEmail(EMAIL)).thenReturn(Optional.of(employee(EmployeeStatus.ACTIVE)));
            when(permissionService.getEmployeePermissions(12L)).thenReturn(Set.of());
            when(dataScopeService.getScopesByEmployeeId(12L)).thenReturn(Set.of());

            AuthResponse response = authService.getSession(EMAIL, null);

            assertThat(response.getEmployeeId()).isEqualTo(12L);
            assertThat(response.getTokenExpiresAt()).isNull();
            assertThat(response.getAccessToken()).isNull();
        }
    }

    @Nested
    @DisplayName("changePassword")
    class ChangePassword {

        @Test
        @DisplayName("correct current password → new hash, old tokens revoked, fresh token returned, CRITICAL audit")
        void success() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(emp));
            when(employeeRepository.save(emp)).thenReturn(emp);
            when(passwordEncoder.matches("old-secret", "hashed")).thenReturn(true);
            when(passwordEncoder.encode("new-secret-1")).thenReturn("new-hash");
            when(jwtTokenProvider.generateTokenFromEmployeeId(12L, EMAIL, 1)).thenReturn("new-token");
            when(permissionService.getEmployeePermissions(12L)).thenReturn(Set.of());
            when(dataScopeService.getScopesByEmployeeId(12L)).thenReturn(Set.of());

            AuthResponse response = authService.changePassword(12L, ChangePasswordRequest.builder()
                    .currentPassword("old-secret").newPassword("new-secret-1").build());

            assertThat(emp.getPasswordHash()).isEqualTo("new-hash");
            assertThat(emp.getTokenVersion()).isEqualTo(1);
            assertThat(response.getAccessToken()).isEqualTo("new-token");
            assertThat(response.getTokenType()).isEqualTo("Bearer");
            verify(employeeRepository).save(emp);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(12L), eq("PASSWORD_CHANGE"),
                    eq(AuditLevel.CRITICAL), eq(emp), anyString());
        }

        @Test
        @DisplayName("wrong current password → INVALID_CURRENT_PASSWORD, nothing saved")
        void wrongCurrent() {
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(employee(EmployeeStatus.ACTIVE)));
            when(passwordEncoder.matches("nope", "hashed")).thenReturn(false);

            assertThatThrownBy(() -> authService.changePassword(12L, ChangePasswordRequest.builder()
                    .currentPassword("nope").newPassword("new-secret-1").build()))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "INVALID_CURRENT_PASSWORD");
            verify(employeeRepository, never()).save(any());
        }

        @Test
        @DisplayName("rejected change → token version unchanged (sessions keep working)")
        void rejectedKeepsTokens() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(emp));
            when(passwordEncoder.matches("nope", "hashed")).thenReturn(false);

            assertThatThrownBy(() -> authService.changePassword(12L, ChangePasswordRequest.builder()
                    .currentPassword("nope").newPassword("new-secret-1").build()))
                    .isInstanceOf(BusinessException.class);
            assertThat(emp.getTokenVersion()).isZero();
        }

        @Test
        @DisplayName("new password equal to current → PASSWORD_UNCHANGED")
        void unchanged() {
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(employee(EmployeeStatus.ACTIVE)));
            when(passwordEncoder.matches("same-secret", "hashed")).thenReturn(true);

            assertThatThrownBy(() -> authService.changePassword(12L, ChangePasswordRequest.builder()
                    .currentPassword("same-secret").newPassword("same-secret").build()))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", "PASSWORD_UNCHANGED");
        }
    }

    @Nested
    @DisplayName("refresh tokens")
    class RefreshTokens {

        @Test
        @DisplayName("refresh returns a full session with a new access token and the next refresh token")
        void refresh() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            java.time.Instant expires = java.time.Instant.parse("2027-01-31T00:00:00Z");
            when(refreshTokenService.rotate("old")).thenReturn(
                    new com.wheelshiftpro.service.RefreshTokenService.Issued(emp, "next", expires));
            when(jwtTokenProvider.generateTokenFromEmployeeId(12L, EMAIL, 0)).thenReturn("new-token");
            when(permissionService.getEmployeePermissions(12L)).thenReturn(Set.of());
            when(dataScopeService.getScopesByEmployeeId(12L)).thenReturn(Set.of());

            AuthResponse response = authService.refresh("old");

            assertThat(response.getAccessToken()).isEqualTo("new-token");
            assertThat(response.getRefreshToken()).isEqualTo("next");
            assertThat(response.getRefreshTokenExpiresAt()).isEqualTo(expires);
            assertThat(response.getEmail()).isEqualTo(EMAIL);
        }

        @Test
        @DisplayName("a password change gives a refresh token only when asked for")
        void passwordChange() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(emp));
            when(employeeRepository.save(emp)).thenReturn(emp);
            when(passwordEncoder.matches("old-secret", "hashed")).thenReturn(true);
            when(passwordEncoder.encode("new-secret-1")).thenReturn("new-hash");
            when(refreshTokenService.issue(emp)).thenReturn(new com.wheelshiftpro.service.RefreshTokenService.Issued(
                    emp, "first", java.time.Instant.now()));

            assertThat(authService.changePassword(12L, ChangePasswordRequest.builder().currentPassword("old-secret")
                    .newPassword("new-secret-1").rememberMe(true).build()).getRefreshToken()).isEqualTo("first");
        }

        @Test
        @DisplayName("logout ends the device's refresh token and push registration, whichever is sent")
        void logout() {
            authService.logout(new com.wheelshiftpro.dto.request.LogoutRequest("refresh", null));
            verify(refreshTokenService).revoke("refresh");
            verify(pushDeviceService, never()).unregisterToken(any());

            authService.logout(new com.wheelshiftpro.dto.request.LogoutRequest(null, "push"));
            verify(pushDeviceService).unregisterToken("push");
        }
    }

    @Nested
    @DisplayName("logoutAllSessions")
    class LogoutAllSessions {

        @Test
        @DisplayName("increments the token version and audits HIGH")
        void revokesEveryToken() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(emp));

            authService.logoutAllSessions(12L);

            assertThat(emp.getTokenVersion()).isEqualTo(1);
            verify(employeeRepository).save(emp);
            verify(auditService).log(eq(AuditCategory.EMPLOYEE), eq(12L), eq("LOGOUT_ALL_SESSIONS"),
                    eq(AuditLevel.HIGH), eq(emp), anyString());
        }
    }

    @Nested
    @DisplayName("updateProfile")
    class UpdateProfile {

        @Test
        @DisplayName("updates name/phone/image only and returns the refreshed session")
        void success() {
            Employee emp = employee(EmployeeStatus.ACTIVE);
            when(employeeRepository.findById(12L)).thenReturn(Optional.of(emp));
            when(employeeRepository.save(emp)).thenReturn(emp);
            when(permissionService.getEmployeePermissions(12L)).thenReturn(Set.of());
            when(dataScopeService.getScopesByEmployeeId(12L)).thenReturn(Set.of());

            AuthResponse response = authService.updateProfile(12L, UpdateMyProfileRequest.builder()
                    .name("  Priya N.  ").phone(" ").profileImageId("img-1").build(), null);

            assertThat(emp.getName()).isEqualTo("Priya N.");
            assertThat(emp.getPhone()).isNull();
            assertThat(emp.getProfileImageId()).isEqualTo("img-1");
            assertThat(emp.getEmail()).isEqualTo(EMAIL);
            assertThat(emp.getPosition()).isEqualTo("Sales Executive");
            assertThat(response.getName()).isEqualTo("Priya N.");
        }
    }
}
