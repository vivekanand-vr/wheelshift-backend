package com.wheelshiftpro.security;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Access-matrix regression test. For every controller method it evaluates the real {@code @PreAuthorize}
 * expression with Spring's {@link DefaultMethodSecurityExpressionHandler} against an authentication carrying
 * each role's production authorities ({@link EmployeeUserDetails}, i.e. {@link RolePermissions}), with the
 * {@code @recordAccess} ACL bean answering {@code false}, and compares the roles that pass with
 * {@code src/test/resources/rbac/endpoint-roles-baseline.csv} — the role lists the endpoints had when they
 * were gated with {@code hasAnyRole(...)}. Deviations must be listed below with a reason.
 *
 * <p>Expressions that depend on parameters only do so through {@code @recordAccess.canRead/canWrite(..., #id)},
 * an OR-ed ACL alternative; with the bean answering false the result is the pure permission gate. Ownership
 * ("self or {@code notifications:admin}") is checked inside the method, not in the expression, so the
 * self-service endpoints evaluate to "any authenticated employee"; they are listed in {@link #SELF_SERVICE}.
 */
class EndpointAccessMatrixTest {

    private static final List<RoleType> ROLES = List.of(RoleType.values());

    /** Deliberately without {@code @PreAuthorize}: login and the signed public file URL (URL rules decide). */
    private static final Set<String> PUBLIC = Set.of(
            "AuthController#login", "AuthController#getCurrentUser", "AuthController#changePassword",
            "AuthController#updateProfile", "AuthController#validateSession", "AuthController#logout",
            "AuthController#logoutAll", "FileStorageController#downloadFileWithSignature",
            "AuthController#forgotPassword", "AuthController#resetPassword", "AuthController#refresh");

    /** Public endpoints added after the baseline (issue 025: anonymous by design, rate-limited, reveal nothing). */
    private static final Set<String> ADDED_PUBLIC = Set.of("AuthController#forgotPassword", "AuthController#resetPassword",
            // the refresh token in the body is the credential
            "AuthController#refresh");

    /** {@code isAuthenticated()} on purpose: the employee's own data (ownership checked in code) or reference data. */
    private static final Set<String> SELF_SERVICE = Set.of(
            "DashboardController#getCurrentUserDashboard",
            "MetaController#getEnums", "MetaController#getFileTypes",
            "NotificationController#getMyNotifications", "NotificationController#getMyUnreadCount",
            "NotificationController#getMyStats", "NotificationController#markAllMineAsRead",
            "NotificationController#issueStreamTicket", "NotificationController#streamMyNotifications",
            "NotificationController#getNotificationsForRecipient", "NotificationController#getNotificationById",
            "NotificationController#markAsRead", "NotificationController#markAllAsRead",
            "NotificationController#getStats", "NotificationController#getUnreadCount",
            "NotificationController#streamNotifications",
            "NotificationPreferenceController#getMyPreferences", "NotificationPreferenceController#upsertMyPreference",
            "NotificationPreferenceController#createOrUpdatePreference", "NotificationPreferenceController#getPreferenceById",
            "NotificationPreferenceController#getPreferencesForPrincipal", "NotificationPreferenceController#deletePreference",
            "PushDeviceController#registerDevice", "PushDeviceController#getMyDevices",
            "PushDeviceController#unregisterDevice");

    /** In the baseline, no longer in the code — roles and permissions are fixed in code now. */
    private static final Map<String, String> REMOVED = Map.of(
            "PermissionController#createPermission", "custom permissions would never be enforced; catalog is code",
            "PermissionController#updatePermission", "catalog is code",
            "PermissionController#deletePermission", "catalog is code",
            "RoleController#createRole", "roles are the fixed RoleType enum",
            "RoleController#updateRole", "roles are fixed",
            "RoleController#deleteRole", "roles are fixed",
            "RoleController#addPermissionToRole", "role → permission matrix is code (RolePermissions)",
            "RoleController#removePermissionFromRole", "role → permission matrix is code (RolePermissions)");

    /** Not in the baseline: new endpoints and the roles expected to reach them. */
    private static final Map<String, Set<RoleType>> ADDED = Map.of(
            "PermissionController#getRolePermissionMatrix", EnumSet.of(RoleType.SUPER_ADMIN, RoleType.ADMIN),
            // issue 017: admin password reset, same roles as PUT /employees/{id}/status
            "EmployeeController#resetEmployeePassword", EnumSet.of(RoleType.SUPER_ADMIN, RoleType.ADMIN),
            // issue 012: explicit unassign, same roles as PUT /tasks/{id}/assign
            "TaskController#unassignTask", EnumSet.of(RoleType.SUPER_ADMIN, RoleType.ADMIN, RoleType.STORE_MANAGER),
            // issue 030: file access log, same roles as GET /files/statistics (files:admin)
            "FileStorageController#getFileAccessLog", EnumSet.of(RoleType.SUPER_ADMIN, RoleType.ADMIN),
            // the signed-in employee's own phones
            "PushDeviceController#registerDevice", EnumSet.allOf(RoleType.class),
            "PushDeviceController#getMyDevices", EnumSet.allOf(RoleType.class),
            "PushDeviceController#unregisterDevice", EnumSet.allOf(RoleType.class));

    /**
     * Endpoints whose role set intentionally differs from the baseline: store managers read reservations, because
     * they hold and hand over the reserved vehicles. (The move to permissions itself kept every role's access; the
     * escalation fixes are business rules inside the RBAC services, not expression changes.)
     */
    private static final Set<RoleType> RESERVATION_READERS = EnumSet.of(RoleType.SUPER_ADMIN, RoleType.ADMIN,
            RoleType.SALES, RoleType.FINANCE, RoleType.STORE_MANAGER);
    private static final Map<String, Set<RoleType>> CHANGED = Map.of(
            "ReservationController#getReservationById", RESERVATION_READERS,
            "ReservationController#getAllReservations", RESERVATION_READERS,
            "ReservationController#getReservationsByStatus", RESERVATION_READERS,
            "ReservationController#getReservationsByClient", RESERVATION_READERS,
            "ReservationController#getActiveReservations", RESERVATION_READERS,
            "ReservationController#getExpiringReservations", RESERVATION_READERS);

    private static final Pattern AUTHORITY_LITERAL = Pattern.compile("has(?:Any)?Authority\\(([^)]*)\\)");

    private static DefaultMethodSecurityExpressionHandler handler;
    private static Map<String, Method> endpoints;
    private static Map<String, String> baseline;

    @BeforeAll
    static void setUp() throws Exception {
        RecordAccess recordAccess = mock(RecordAccess.class);
        when(recordAccess.canRead(any(), any())).thenReturn(false);
        when(recordAccess.canWrite(any(), any())).thenReturn(false);
        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("recordAccess", recordAccess);
        context.refresh();
        handler = new DefaultMethodSecurityExpressionHandler();
        handler.setApplicationContext(context);

        endpoints = scanEndpoints();
        baseline = readBaseline();
    }

    static Map<String, Method> scanEndpoints() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Map<String, Method> found = new TreeMap<>();
        for (BeanDefinition bd : scanner.findCandidateComponents("com.wheelshiftpro.controller")) {
            Class<?> type = Class.forName(bd.getBeanClassName());
            for (Method m : type.getDeclaredMethods()) {
                if (Modifier.isPublic(m.getModifiers()) && !m.isSynthetic()
                        && AnnotatedElementUtils.hasAnnotation(m, RequestMapping.class)) {
                    String key = type.getSimpleName() + "#" + m.getName();
                    assertThat(found.put(key, m)).as("overloaded endpoint method %s", key).isNull();
                }
            }
        }
        return found;
    }

    static Map<String, String> readBaseline() throws Exception {
        Map<String, String> rows = new TreeMap<>();
        try (var in = EndpointAccessMatrixTest.class.getResourceAsStream("/rbac/endpoint-roles-baseline.csv");
             var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8))) {
            reader.lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).forEach(l -> {
                String[] parts = l.split(",", 3);
                rows.put(parts[0], parts[1]);
            });
        }
        return rows;
    }

    static String expressionOf(Method m) {
        PreAuthorize pa = AnnotationUtils.findAnnotation(m, PreAuthorize.class);
        if (pa == null) {
            pa = AnnotationUtils.findAnnotation(m.getDeclaringClass(), PreAuthorize.class);
        }
        return pa == null ? null : pa.value();
    }

    static Authentication authenticationFor(RoleType role, String... customPermissions) {
        Employee e = RbacTestSupport.employee(7L, role);
        EmployeeUserDetails principal = RbacTestSupport.principal(e, customPermissions);
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    static boolean allows(Method m, Authentication auth) throws Exception {
        Object[] args = new Object[m.getParameterCount()]; // #id = null; @recordAccess answers false anyway
        EvaluationContext ctx = handler.createEvaluationContext(() -> auth, new SimpleMethodInvocation(null, m, args));
        Expression expression = handler.getExpressionParser().parseExpression(expressionOf(m));
        return Boolean.TRUE.equals(expression.getValue(ctx, Boolean.class));
    }

    static Set<RoleType> allowedRoles(Method m) throws Exception {
        Set<RoleType> allowed = EnumSet.noneOf(RoleType.class);
        for (RoleType role : ROLES) {
            if (allows(m, authenticationFor(role))) {
                allowed.add(role);
            }
        }
        return allowed;
    }

    static Set<RoleType> parseRoles(String cell) {
        return Arrays.stream(cell.split("\\|")).map(RoleType::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(RoleType.class)));
    }

    @Test
    @DisplayName("every endpoint lets exactly the baseline roles through (except listed, intentional changes)")
    void rolesMatchBaseline() throws Exception {
        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<String, Method> e : endpoints.entrySet()) {
            String key = e.getKey();
            if (PUBLIC.contains(key)) {
                continue;
            }
            Set<RoleType> actual = allowedRoles(e.getValue());
            Set<RoleType> expected = CHANGED.containsKey(key) ? CHANGED.get(key)
                    : ADDED.containsKey(key) ? ADDED.get(key)
                    : baseline.containsKey(key) ? parseRoles(baseline.get(key)) : null;
            if (expected == null) {
                mismatches.add(key + ": not in the baseline — add it to ADDED with the roles it should allow");
            } else if (!expected.equals(actual)) {
                mismatches.add(key + ": expected " + expected + " but " + actual + " (" + expressionOf(e.getValue()) + ")");
            }
        }
        assertThat(mismatches).isEmpty();
    }

    @Test
    @DisplayName("every baseline endpoint still exists, or is listed as removed")
    void baselineEndpointsExist() {
        Set<String> missing = new TreeSet<>(baseline.keySet());
        missing.removeAll(endpoints.keySet());
        assertThat(missing).containsExactlyInAnyOrderElementsOf(REMOVED.keySet());
        assertThat(ADDED.keySet()).allMatch(k -> !baseline.containsKey(k));
    }

    @Test
    @DisplayName("every endpoint has @PreAuthorize, except the deliberately public ones")
    void everyEndpointIsAnnotated() {
        Set<String> unannotated = endpoints.entrySet().stream().filter(e -> expressionOf(e.getValue()) == null)
                .map(Map.Entry::getKey).collect(Collectors.toCollection(TreeSet::new));
        assertThat(unannotated).containsExactlyInAnyOrderElementsOf(PUBLIC);
        PUBLIC.stream().filter(p -> !ADDED_PUBLIC.contains(p))
                .forEach(p -> assertThat(baseline.get(p)).as(p).isEqualTo("PUBLIC"));
        ADDED_PUBLIC.forEach(p -> assertThat(baseline).as(p).doesNotContainKey(p));
    }

    @Test
    @DisplayName("isAuthenticated() only on the listed self-service endpoints; no role checks left")
    void permissionGatesEverywhere() {
        Set<String> authenticatedOnly = new TreeSet<>();
        endpoints.forEach((key, m) -> {
            String expression = expressionOf(m);
            if (expression == null) {
                return;
            }
            assertThat(expression).as(key).doesNotContain("hasRole").doesNotContain("hasAnyRole");
            if (expression.strip().equals("isAuthenticated()")) {
                authenticatedOnly.add(key);
            } else {
                assertThat(expression).as(key).containsPattern(AUTHORITY_LITERAL);
            }
        });
        assertThat(authenticatedOnly).containsExactlyInAnyOrderElementsOf(SELF_SERVICE);
    }

    @Test
    @DisplayName("every permission used by an endpoint is in the catalog, and every catalog permission is used")
    void permissionsComeFromTheCatalog() {
        Set<String> used = new TreeSet<>();
        endpoints.values().stream().map(EndpointAccessMatrixTest::expressionOf).filter(Objects::nonNull).forEach(expr -> {
            Matcher m = AUTHORITY_LITERAL.matcher(expr);
            while (m.find()) {
                Arrays.stream(m.group(1).split(",")).map(s -> s.strip().replace("'", "")).forEach(used::add);
            }
        });
        Set<String> catalog = Arrays.stream(PermissionCode.values()).map(PermissionCode::code)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(catalog).containsAll(used);
        assertThat(used).containsExactlyInAnyOrderElementsOf(catalog);
    }

    @Test
    @DisplayName("a custom grant opens the endpoint gated on it: INSPECTOR + inquiries:read can list inquiries")
    void customGrantChangesAccess() throws Exception {
        Method list = endpoints.get("InquiryController#getAllInquiries");
        Method byId = endpoints.get("InquiryController#getInquiryById");

        assertThat(allows(list, authenticationFor(RoleType.INSPECTOR))).isFalse();
        assertThat(allows(list, authenticationFor(RoleType.INSPECTOR, "inquiries:read"))).isTrue();
        assertThat(allows(byId, authenticationFor(RoleType.INSPECTOR, "inquiries:read"))).isTrue();
        // a different grant does not
        assertThat(allows(list, authenticationFor(RoleType.INSPECTOR, "clients:write"))).isFalse();
        // codes outside the catalog are ignored even if stored as grants
        assertThat(allows(endpoints.get("ClientController#deleteClient"), authenticationFor(RoleType.INSPECTOR, "clients:destroy")))
                .isFalse();
    }

    @Test
    @DisplayName("custom grants of RBAC permissions open the RBAC endpoints (e.g. FINANCE + rbac:read)")
    void customRbacGrant() throws Exception {
        Method roles = endpoints.get("RoleController#getAllRoles");
        assertThat(allows(roles, authenticationFor(RoleType.FINANCE))).isFalse();
        assertThat(allows(roles, authenticationFor(RoleType.FINANCE, "rbac:read"))).isTrue();
    }
}
