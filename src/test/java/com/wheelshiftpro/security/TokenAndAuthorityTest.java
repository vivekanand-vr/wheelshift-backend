package com.wheelshiftpro.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.config.JacksonConfig;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.rbac.RoleType;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class TokenAndAuthorityTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-unit-test-secret";

    private static JwtTokenProvider provider(long expirationMs) {
        JwtTokenProvider p = new JwtTokenProvider();
        ReflectionTestUtils.setField(p, "jwtSecret", SECRET);
        ReflectionTestUtils.setField(p, "jwtExpirationMs", expirationMs);
        return p;
    }

    @Test
    @DisplayName("checkToken: valid / expired / garbage / wrong-signature are told apart")
    void tokenStatuses() {
        JwtTokenProvider live = provider(60_000);

        assertThat(live.checkToken(live.generateTokenFromEmployeeId(1L, "a@b.c")))
                .isEqualTo(JwtTokenProvider.TokenStatus.VALID);
        assertThat(provider(-1_000).checkToken(provider(-1_000).generateTokenFromEmployeeId(1L, "a@b.c")))
                .isEqualTo(JwtTokenProvider.TokenStatus.EXPIRED);
        assertThat(live.checkToken("not-a-jwt")).isEqualTo(JwtTokenProvider.TokenStatus.INVALID);

        String foreign = Jwts.builder().subject("1").expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("a-completely-different-secret-key-for-testing-1234".getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThat(live.checkToken(foreign)).isEqualTo(JwtTokenProvider.TokenStatus.INVALID);
    }

    @Test
    @DisplayName("validateToken stays a boolean view of checkToken")
    void validateTokenCompatible() {
        JwtTokenProvider live = provider(60_000);

        assertThat(live.validateToken(live.generateTokenFromEmployeeId(1L, "a@b.c"))).isTrue();
        assertThat(live.validateToken("garbage")).isFalse();
    }

    private static MockHttpServletResponse commence(String attribute) throws Exception {
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        CustomAuthenticationEntryPoint entryPoint = new CustomAuthenticationEntryPoint(mapper);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/cars");
        if (attribute != null) {
            request.setAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE, attribute);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        entryPoint.commence(request, response, new BadCredentialsException("x"));
        return response;
    }

    @Test
    @DisplayName("401 body carries TOKEN_EXPIRED / INVALID_TOKEN when the filter recorded why, else AUTHENTICATION_REQUIRED")
    void entryPointCodes() throws Exception {
        assertThat(commence("TOKEN_EXPIRED").getContentAsString())
                .contains("\"code\":\"TOKEN_EXPIRED\"").contains("expired");
        assertThat(commence("INVALID_TOKEN").getContentAsString()).contains("\"code\":\"INVALID_TOKEN\"");
        MockHttpServletResponse missing = commence(null);
        assertThat(missing.getStatus()).isEqualTo(401);
        assertThat(missing.getContentAsString()).contains("\"code\":\"AUTHENTICATION_REQUIRED\"");
    }

    @Test
    @DisplayName("authorities = ROLE_<role> + the role's matrix permissions + catalog custom grants")
    void authoritiesComeFromTheMatrix() {
        // a permission row stored on the role in the database is ignored: the code matrix is the source
        Permission stale = new Permission();
        stale.setName("cars:manage");
        Role role = Role.builder().name(RoleType.SALES).permissions(new HashSet<>(Set.of(stale)))
                .employees(new HashSet<>()).build();
        Employee e = Employee.builder().email("e@wheelshift.com").passwordHash("x").status(EmployeeStatus.ACTIVE)
                .roles(new HashSet<>(Set.of(role))).build();
        e.setId(7L);

        Set<String> authorities = new EmployeeUserDetails(e, Set.of("inquiries:delete", "reports:export"))
                .getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());

        Set<String> expected = new HashSet<>();
        expected.add("ROLE_SALES");
        RolePermissions.of(RoleType.SALES).forEach(p -> expected.add(p.code()));
        expected.add("inquiries:delete");               // catalog custom grant
        assertThat(authorities).containsExactlyInAnyOrderElementsOf(expected)
                .doesNotContain("cars:manage", "reports:export"); // not in the catalog
        assertThat(new EmployeeUserDetails(e).getAuthorities().stream().map(GrantedAuthority::getAuthority))
                .doesNotContain("inquiries:delete");
    }
}
