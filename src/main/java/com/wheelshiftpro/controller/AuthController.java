package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.request.ChangePasswordRequest;
import com.wheelshiftpro.dto.request.LoginRequest;
import com.wheelshiftpro.dto.request.UpdateMyProfileRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.AuthResponse;
import com.wheelshiftpro.dto.response.SessionValidationResponse;
import com.wheelshiftpro.exception.SessionExpiredException;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

/**
 * Controller for authentication endpoints.
 *
 * <p>All responses use the standard {@link ApiResponse} envelope. Failures are returned
 * by {@code GlobalExceptionHandler} as {@code ErrorResponse}:
 * <ul>
 *   <li>401 {@code AUTHENTICATION_FAILED} — unknown email or wrong password (same message for both)</li>
 *   <li>403 {@code ACCOUNT_INACTIVE} — valid credentials, but the account is INACTIVE / SUSPENDED</li>
 *   <li>429 {@code TOO_MANY_LOGIN_ATTEMPTS} — too many attempts from the IP or failures for the email
 *       ({@code Retry-After} header gives the seconds to wait)</li>
 *   <li>401 {@code SESSION_EXPIRED} — {@code /me} called without a valid token</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Authentication", description = "JWT-based authentication and authorization endpoints")
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;
    private final com.wheelshiftpro.service.PasswordResetService passwordResetService;

    @PostMapping("/login")
    @Operation(summary = "Login",
               description = "Authenticate an employee and return a JWT with profile, roles, effective permissions, data scopes and token expiry")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request,
                                                           HttpServletRequest httpRequest) {
        // getRemoteAddr is the real client when server.forward-headers-strategy trusts the proxy (see prod profile)
        AuthResponse response = authService.login(request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.success("Login successful", response));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh the session",
               description = "Exchanges the refreshToken from a login with rememberMe for a new accessToken and refreshToken. "
                       + "Works once per token: store the new one. 401 SESSION_EXPIRED when it is unknown, used, expired "
                       + "or revoked; then log in again.")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            @Valid @RequestBody com.wheelshiftpro.dto.request.RefreshTokenRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Session refreshed", authService.refresh(request.getRefreshToken())));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Forgot password",
               description = "Emails a single-use reset link (30 minutes) when the address belongs to an active employee. "
                       + "Always 200 with the same message, so it never reveals whether the email exists. Rate-limited.")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody com.wheelshiftpro.dto.request.ForgotPasswordRequest request,
            HttpServletRequest httpRequest) {
        passwordResetService.requestReset(request.getEmail(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.<Void>success(
                "If that email belongs to an account, a reset link has been sent", null));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password",
               description = "Sets a new password from the emailed reset or invitation link. The link is single-use; "
                       + "every existing session is signed out. 409 INVALID_RESET_TOKEN for an unknown, used or expired link.")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody com.wheelshiftpro.dto.request.ResetPasswordRequest request,
            HttpServletRequest httpRequest) {
        passwordResetService.resetPassword(request.getToken(), request.getNewPassword(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.<Void>success("Password set. You can now log in.", null));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current session",
               description = "Profile, roles, effective permissions (role + custom), data scopes and token expiry of the authenticated employee")
    public ResponseEntity<ApiResponse<AuthResponse>> getCurrentUser(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        EmployeeUserDetails principal = requireEmployee(authentication);
        AuthResponse response = authService.getSession(principal.getEmail(), extractToken(authorization));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PutMapping("/me/password")
    @Operation(summary = "Change my password",
               description = "Requires the current password. 409 INVALID_CURRENT_PASSWORD / PASSWORD_UNCHANGED. "
                       + "Every token issued before the change is revoked (401 TOKEN_REVOKED on every device, "
                       + "including the token used for this call). The response carries a new session with a "
                       + "fresh accessToken: replace the stored token with it.")
    public ResponseEntity<ApiResponse<AuthResponse>> changePassword(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request) {
        EmployeeUserDetails principal = requireEmployee(authentication);
        AuthResponse response = authService.changePassword(principal.getId(), request);
        return ResponseEntity.ok(ApiResponse.success("Password changed successfully", response));
    }

    @PutMapping("/me/profile")
    @Operation(summary = "Update my profile",
               description = "Updates name, phone and profile image of the authenticated employee; returns the refreshed session")
    public ResponseEntity<ApiResponse<AuthResponse>> updateProfile(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody UpdateMyProfileRequest request) {
        EmployeeUserDetails principal = requireEmployee(authentication);
        AuthResponse response = authService.updateProfile(principal.getId(), request, extractToken(authorization));
        return ResponseEntity.ok(ApiResponse.success("Profile updated successfully", response));
    }

    @GetMapping("/validate-session")
    @Operation(summary = "Validate token", description = "Check if current JWT token is valid and active")
    public ResponseEntity<ApiResponse<SessionValidationResponse>> validateSession(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof EmployeeUserDetails principal)) {
            log.debug("Token validation failed: no valid authentication");
            return ResponseEntity.ok(ApiResponse.success(SessionValidationResponse.builder()
                    .valid(false)
                    .expired(true)
                    .message("Token expired or invalid")
                    .errorCode("TOKEN_EXPIRED")
                    .build()));
        }

        return ResponseEntity.ok(ApiResponse.success(SessionValidationResponse.builder()
                .valid(true)
                .expired(false)
                .message("Token is valid")
                .employeeId(principal.getId())
                .email(principal.getEmail())
                .build()));
    }

    @PostMapping("/logout-all")
    @Operation(summary = "Log out of all sessions",
               description = "Revokes every access token of the authenticated employee, on every device, including "
                       + "the one used for this call (they get 401 TOKEN_REVOKED). Log in again afterwards.")
    public ResponseEntity<ApiResponse<Void>> logoutAll(Authentication authentication) {
        EmployeeUserDetails principal = requireEmployee(authentication);
        authService.logoutAllSessions(principal.getId());
        SecurityContextHolder.clearContext();
        return ResponseEntity.ok(ApiResponse.<Void>success("Signed out of all sessions", null));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout", description = "Logout current user (client should discard JWT token). "
            + "Only this device: other sessions stay signed in. Use POST /logout-all to revoke every token. "
            + "The mobile app sends its refreshToken and pushToken, which stop working.")
    public ResponseEntity<ApiResponse<Void>> logout(
            @Valid @RequestBody(required = false) com.wheelshiftpro.dto.request.LogoutRequest request) {
        if (request != null) {
            authService.logout(request);
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.ok(ApiResponse.<Void>success(
                "Logout successful. Please discard the JWT token on client side.", null));
    }

    /**
     * /api/v1/auth/** is permitAll, so an unauthenticated call arrives here with an
     * anonymous principal rather than being rejected by the filter chain.
     */
    private EmployeeUserDetails requireEmployee(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof EmployeeUserDetails principal) {
            return principal;
        }
        throw new SessionExpiredException("No authenticated employee for this request");
    }

    private String extractToken(String authorization) {
        if (StringUtils.hasText(authorization) && authorization.startsWith(BEARER_PREFIX)) {
            return authorization.substring(BEARER_PREFIX.length());
        }
        return null;
    }
}
