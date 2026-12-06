package com.wheelshiftpro.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.wheelshiftpro.service.notifications.SseTicketService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * JWT Authentication Filter
 * Intercepts requests and validates JWT tokens.
 *
 * <p>The notification SSE stream ({@value #SSE_STREAM_PATH}) may alternatively be authenticated
 * with a one-time {@code ?ticket=} (see {@code POST /api/v1/notifications/stream-ticket}), because
 * a browser's native {@code EventSource} cannot send an Authorization header.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** Request attribute holding the 401 error code for a rejected token. */
    public static final String AUTH_ERROR_ATTRIBUTE = "wheelshift.auth.error";
    static final String SSE_STREAM_PATH = "/api/v1/notifications/stream/me";
    private static final String TICKET_PARAM = "ticket";

    private final JwtTokenProvider tokenProvider;
    private final EmployeeUserDetailsService userDetailsService;
    private final SseTicketService sseTicketService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, 
                                    HttpServletResponse response, 
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String jwt = getJwtFromRequest(request);

            JwtTokenProvider.TokenStatus tokenStatus = StringUtils.hasText(jwt)
                    ? tokenProvider.checkToken(jwt) : null;
            if (tokenStatus != null && tokenStatus != JwtTokenProvider.TokenStatus.VALID) {
                // Remember why, so CustomAuthenticationEntryPoint can answer TOKEN_EXPIRED / INVALID_TOKEN
                request.setAttribute(AUTH_ERROR_ATTRIBUTE, tokenStatus == JwtTokenProvider.TokenStatus.EXPIRED
                        ? "TOKEN_EXPIRED" : "INVALID_TOKEN");
            }
            if (tokenStatus == JwtTokenProvider.TokenStatus.VALID) {
                authenticateWithToken(request, jwt);
            } else if (jwt == null && isSseStreamRequest(request)) {
                authenticateWithTicket(request);
            }
        } catch (Exception ex) {
            log.error("Could not set user authentication in security context", ex);
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Authenticates a correctly signed, unexpired token. The employee is reloaded on every request, so a
     * token is refused (and the reason recorded for {@link CustomAuthenticationEntryPoint}) when:
     * <ul>
     *   <li>the employee no longer exists: {@code INVALID_TOKEN};</li>
     *   <li>the account is not ACTIVE: {@code ACCOUNT_DISABLED};</li>
     *   <li>the token was issued before the employee's tokens were revoked: {@code TOKEN_REVOKED}.</li>
     * </ul>
     */
    private void authenticateWithToken(HttpServletRequest request, String jwt) {
        Long employeeId = tokenProvider.getEmployeeIdFromToken(jwt);

        EmployeeUserDetails userDetails;
        try {
            userDetails = userDetailsService.loadUserById(employeeId);
        } catch (UsernameNotFoundException e) {
            log.warn("Token rejected: employee {} no longer exists", employeeId);
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, "INVALID_TOKEN");
            return;
        }
        if (!userDetails.isEnabled()) {
            log.warn("Token rejected for inactive employee {}", employeeId);
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, "ACCOUNT_DISABLED");
            return;
        }
        if (tokenProvider.getTokenVersionFromToken(jwt) != userDetails.getTokenVersion()) {
            log.info("Token rejected for employee {}: revoked (token version is stale)", employeeId);
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, "TOKEN_REVOKED");
            return;
        }

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        log.debug("Set authentication for employee ID: {}", employeeId);
    }

    private boolean isSseStreamRequest(HttpServletRequest request) {
        return "GET".equalsIgnoreCase(request.getMethod())
                && SSE_STREAM_PATH.equals(request.getRequestURI())
                && StringUtils.hasText(request.getParameter(TICKET_PARAM));
    }

    /**
     * Authenticates the SSE stream with a single-use ticket. Inactive employees are rejected.
     */
    private void authenticateWithTicket(HttpServletRequest request) {
        sseTicketService.redeemTicket(request.getParameter(TICKET_PARAM)).ifPresentOrElse(employeeId -> {
            UserDetails userDetails = userDetailsService.loadUserById(employeeId);
            if (!userDetails.isEnabled()) {
                log.warn("SSE ticket rejected for inactive employee {}", employeeId);
                return;
            }
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            log.debug("SSE stream authenticated by ticket for employee ID: {}", employeeId);
        }, () -> log.debug("Invalid or expired SSE ticket"));
    }

    /**
     * Extract JWT token from Authorization header
     */
    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        
        return null;
    }
}
