package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.service.notifications.PushDeviceService;
import com.wheelshiftpro.service.RefreshTokenService;
import com.wheelshiftpro.dto.request.LogoutRequest;
import com.wheelshiftpro.dto.request.ChangePasswordRequest;
import com.wheelshiftpro.dto.request.LoginRequest;
import com.wheelshiftpro.dto.request.UpdateMyProfileRequest;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.dto.response.AuthResponse;
import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.AccountInactiveException;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.security.JwtTokenProvider;
import com.wheelshiftpro.service.AuthService;
import com.wheelshiftpro.service.EmployeeService;
import com.wheelshiftpro.service.LoginAttemptService;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.PermissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    static final String INVALID_CREDENTIALS = "Invalid email or password";

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final EmployeeService employeeService;
    private final PermissionService permissionService;
    private final DataScopeService dataScopeService;
    private final PasswordEncoder passwordEncoder;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final LoginAttemptService loginAttemptService;
    private final RefreshTokenService refreshTokenService;
    private final PushDeviceService pushDeviceService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthResponse login(LoginRequest request, String clientIp) {
        String email = request.getEmail();
        loginAttemptService.checkAllowed(email, clientIp);
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, request.getPassword()));
        } catch (DisabledException e) {
            // Spring checks account status before the password. Only reveal the account
            // status when the password is correct; otherwise respond exactly like an
            // unknown email so that account existence cannot be probed.
            Employee employee = employeeService.findByEmail(email)
                    .orElseThrow(() -> new BadCredentialsException(INVALID_CREDENTIALS));
            if (employee.getPasswordHash() != null
                    && passwordEncoder.matches(request.getPassword(), employee.getPasswordHash())) {
                log.warn("Login rejected for inactive employee {} (status {})",
                        employee.getId(), employee.getStatus());
                throw new AccountInactiveException("Your account is "
                        + employee.getStatus().name().toLowerCase()
                        + ". Please contact your administrator.");
            }
            loginAttemptService.recordFailure(email, clientIp);
            throw new BadCredentialsException(INVALID_CREDENTIALS);
        } catch (AuthenticationException e) {
            log.warn("Login failed: {}", e.getClass().getSimpleName());
            loginAttemptService.recordFailure(email, clientIp);
            throw new BadCredentialsException(INVALID_CREDENTIALS);
        }
        loginAttemptService.recordSuccess(email);

        String jwt = jwtTokenProvider.generateToken(authentication);
        Employee employee = employeeService.findByEmail(email)
                .orElseThrow(() -> new BadCredentialsException(INVALID_CREDENTIALS));
        employeeRepository.markLogin(employee.getId(), LocalDateTime.now());

        AuthResponse response = buildSession(employee, jwt);
        response.setAccessToken(jwt);
        response.setTokenType("Bearer");
        response.setMessage("Login successful");
        if (request.isRememberMe()) {
            addRefreshToken(response, refreshTokenService.issue(employee));
        }
        log.info("Login successful for employee {}", employee.getId());
        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, noRollbackFor = SessionExpiredException.class)
    public AuthResponse refresh(String refreshToken) {
        RefreshTokenService.Issued next = refreshTokenService.rotate(refreshToken);
        Employee employee = next.employee();
        String jwt = jwtTokenProvider.generateTokenFromEmployeeId(employee.getId(), employee.getEmail(),
                employee.getTokenVersion());
        AuthResponse response = buildSession(employee, jwt);
        response.setAccessToken(jwt);
        response.setTokenType("Bearer");
        addRefreshToken(response, next);
        log.debug("Session refreshed for employee {}", employee.getId());
        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void logout(LogoutRequest request) {
        if (StringUtils.hasText(request.getRefreshToken())) {
            refreshTokenService.revoke(request.getRefreshToken());
        }
        if (StringUtils.hasText(request.getPushToken())) {
            pushDeviceService.unregisterToken(request.getPushToken());
        }
    }

    private static void addRefreshToken(AuthResponse response, RefreshTokenService.Issued issued) {
        response.setRefreshToken(issued.token());
        response.setRefreshTokenExpiresAt(issued.expiresAt());
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponse getSession(String email, String accessToken) {
        Employee employee = employeeService.findByEmail(email)
                .orElseThrow(() -> new SessionExpiredException("Employee not found for authenticated user"));
        return buildSession(employee, accessToken);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthResponse changePassword(Long employeeId, ChangePasswordRequest request) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));

        if (employee.getPasswordHash() == null
                || !passwordEncoder.matches(request.getCurrentPassword(), employee.getPasswordHash())) {
            log.warn("Password change rejected for employee {}: wrong current password", employeeId);
            throw new BusinessException("Current password is incorrect", "INVALID_CURRENT_PASSWORD");
        }
        if (request.getNewPassword().equals(request.getCurrentPassword())) {
            throw new BusinessException("New password must differ from the current password", "PASSWORD_UNCHANGED");
        }

        employee.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        // A password change ends every existing session (e.g. the old password leaked)
        employee.revokeTokens();
        Employee saved = employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "PASSWORD_CHANGE", AuditLevel.CRITICAL,
                employee, "Employee changed their own password; existing sessions revoked");
        log.info("Employee {} changed their password", employeeId);

        String jwt = jwtTokenProvider.generateTokenFromEmployeeId(saved.getId(), saved.getEmail(),
                saved.getTokenVersion());
        AuthResponse response = buildSession(saved, jwt);
        response.setAccessToken(jwt);
        response.setTokenType("Bearer");
        response.setMessage("Password changed. Sessions on other devices have been signed out.");
        if (request.isRememberMe()) {
            addRefreshToken(response, refreshTokenService.issue(saved));
        }
        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void logoutAllSessions(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        employee.revokeTokens();
        employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "LOGOUT_ALL_SESSIONS", AuditLevel.HIGH,
                employee, "Employee signed out of all sessions");
        log.info("Employee {} revoked all of their sessions", employeeId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthResponse updateProfile(Long employeeId, UpdateMyProfileRequest request, String accessToken) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));

        employee.setName(request.getName().trim());
        employee.setPhone(StringUtils.hasText(request.getPhone()) ? request.getPhone().trim() : null);
        employee.setProfileImageId(StringUtils.hasText(request.getProfileImageId())
                ? request.getProfileImageId().trim() : null);
        Employee saved = employeeRepository.save(employee);

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "PROFILE_UPDATE", AuditLevel.REGULAR,
                saved, "Employee updated their own profile (name/phone/profile image)");
        return buildSession(saved, accessToken);
    }

    private AuthResponse buildSession(Employee employee, String accessToken) {
        Set<RoleType> roles = employee.getRoles().stream()
                .map(role -> role.getName())
                .collect(Collectors.toCollection(TreeSet::new));

        // Effective permissions = role permissions + custom employee permissions
        Set<String> permissions = new TreeSet<>(permissionService.getEmployeePermissions(employee.getId()));

        List<DataScopeResponse> dataScopes = new ArrayList<>(dataScopeService.getScopesByEmployeeId(employee.getId()));
        dataScopes.sort(Comparator.comparing(DataScopeResponse::getId,
                Comparator.nullsLast(Comparator.naturalOrder())));

        return AuthResponse.builder()
                .employeeId(employee.getId())
                .email(employee.getEmail())
                .name(employee.getName())
                .position(employee.getPosition())
                .status(employee.getStatus())
                .roles(roles)
                .permissions(permissions)
                .dataScopes(dataScopes)
                .tokenExpiresAt(resolveExpiry(accessToken))
                .build();
    }

    private Instant resolveExpiry(String accessToken) {
        if (!StringUtils.hasText(accessToken)) {
            return null;
        }
        try {
            Date expiry = jwtTokenProvider.getExpirationFromToken(accessToken);
            return expiry != null ? expiry.toInstant() : null;
        } catch (Exception e) {
            log.debug("Could not read token expiry: {}", e.getMessage());
            return null;
        }
    }
}
