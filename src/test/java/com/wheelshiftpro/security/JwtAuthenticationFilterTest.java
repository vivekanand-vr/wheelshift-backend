package com.wheelshiftpro.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.JacksonConfig;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.service.notifications.SseTicketService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Token revocation in {@link JwtAuthenticationFilter} (issue 001): disabled accounts and tokens issued before
 * the employee's tokens were revoked are refused, with a reason for the 401 body.
 */
class JwtAuthenticationFilterTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-unit-test-secret";

    private final JwtTokenProvider tokenProvider = provider();
    private final EmployeeUserDetailsService userDetailsService = mock(EmployeeUserDetailsService.class);
    private final JwtAuthenticationFilter filter =
            new JwtAuthenticationFilter(tokenProvider, userDetailsService, mock(SseTicketService.class));

    private static JwtTokenProvider provider() {
        JwtTokenProvider p = new JwtTokenProvider();
        ReflectionTestUtils.setField(p, "jwtSecret", SECRET);
        ReflectionTestUtils.setField(p, "jwtExpirationMs", 60_000L);
        return p;
    }

    private static Employee employee(EmployeeStatus status, int tokenVersion) {
        Employee e = Employee.builder().email("e@wheelshift.com").passwordHash("x").status(status)
                .tokenVersion(tokenVersion).roles(new HashSet<>()).build();
        e.setId(7L);
        return e;
    }

    private MockHttpServletRequest run(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/cars");
        request.addHeader("Authorization", "Bearer " + token);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        return request;
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("current token version + ACTIVE account → authenticated")
    void currentVersionAuthenticates() throws Exception {
        when(userDetailsService.loadUserById(7L))
                .thenReturn(new EmployeeUserDetails(employee(EmployeeStatus.ACTIVE, 3)));

        MockHttpServletRequest request = run(tokenProvider.generateTokenFromEmployeeId(7L, "e@wheelshift.com", 3));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE)).isNull();
    }

    @Test
    @DisplayName("token issued before a revocation (stale version) → not authenticated, TOKEN_REVOKED")
    void staleVersionRejected() throws Exception {
        when(userDetailsService.loadUserById(7L))
                .thenReturn(new EmployeeUserDetails(employee(EmployeeStatus.ACTIVE, 4)));

        MockHttpServletRequest request = run(tokenProvider.generateTokenFromEmployeeId(7L, "e@wheelshift.com", 3));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE)).isEqualTo("TOKEN_REVOKED");
    }

    @Test
    @DisplayName("INACTIVE or SUSPENDED account → not authenticated, ACCOUNT_DISABLED")
    void disabledAccountRejected() throws Exception {
        for (EmployeeStatus status : new EmployeeStatus[]{EmployeeStatus.INACTIVE, EmployeeStatus.SUSPENDED}) {
            when(userDetailsService.loadUserById(7L)).thenReturn(new EmployeeUserDetails(employee(status, 0)));

            MockHttpServletRequest request = run(tokenProvider.generateTokenFromEmployeeId(7L, "e@wheelshift.com", 0));

            assertThat(SecurityContextHolder.getContext().getAuthentication()).as(status.name()).isNull();
            assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE)).isEqualTo("ACCOUNT_DISABLED");
        }
    }

    @Test
    @DisplayName("deleted employee → not authenticated, INVALID_TOKEN")
    void deletedEmployeeRejected() throws Exception {
        when(userDetailsService.loadUserById(7L)).thenThrow(new UsernameNotFoundException("gone"));

        MockHttpServletRequest request = run(tokenProvider.generateTokenFromEmployeeId(7L, "e@wheelshift.com", 0));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE)).isEqualTo("INVALID_TOKEN");
    }

    @Test
    @DisplayName("tokens issued before token versions existed (no ver claim) count as version 0")
    void legacyTokenIsVersionZero() throws Exception {
        String legacy = Jwts.builder().subject("7").claim("email", "e@wheelshift.com")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
        assertThat(tokenProvider.getTokenVersionFromToken(legacy)).isZero();

        when(userDetailsService.loadUserById(7L))
                .thenReturn(new EmployeeUserDetails(employee(EmployeeStatus.ACTIVE, 0)));
        run(legacy);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();

        SecurityContextHolder.clearContext();
        when(userDetailsService.loadUserById(7L))
                .thenReturn(new EmployeeUserDetails(employee(EmployeeStatus.ACTIVE, 1)));
        run(legacy);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("401 body explains TOKEN_REVOKED and ACCOUNT_DISABLED")
    void entryPointMessages() throws Exception {
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        CustomAuthenticationEntryPoint entryPoint = new CustomAuthenticationEntryPoint(mapper);
        for (String code : new String[]{"TOKEN_REVOKED", "ACCOUNT_DISABLED"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/cars");
            request.setAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE, code);
            MockHttpServletResponse response = new MockHttpServletResponse();

            entryPoint.commence(request, response, new BadCredentialsException("x"));

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentAsString()).contains("\"code\":\"" + code + "\"")
                    .doesNotContain("You must be logged in");
        }
    }
}
