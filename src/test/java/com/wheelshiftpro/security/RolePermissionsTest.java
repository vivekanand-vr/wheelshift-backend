package com.wheelshiftpro.security;

import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The permission catalog and the role → permission matrix. */
class RolePermissionsTest {

    @Test
    @DisplayName("SUPER_ADMIN holds every catalog permission")
    void superAdminHasAll() {
        assertThat(RolePermissions.of(RoleType.SUPER_ADMIN)).containsExactlyInAnyOrder(PermissionCode.values());
    }

    @Test
    @DisplayName("every role is in the matrix, and no role holds more than SUPER_ADMIN")
    void everyRoleMapped() {
        assertThat(RolePermissions.matrix().keySet()).containsExactlyInAnyOrder(RoleType.values());
        for (RoleType role : RoleType.values()) {
            assertThat(RolePermissions.of(role)).as(role.name()).isNotEmpty();
        }
    }

    @Test
    @DisplayName("catalog codes are unique, well-formed resource:action strings with a description")
    void catalogIsWellFormed() {
        List<String> codes = Arrays.stream(PermissionCode.values()).map(PermissionCode::code).toList();
        assertThat(codes).doesNotHaveDuplicates();
        for (PermissionCode p : PermissionCode.values()) {
            assertThat(p.code()).as(p.name()).matches("[a-z][a-z-]*(:[a-z][a-z-]*)+");
            assertThat(p.description()).as(p.name()).isNotBlank().hasSizeLessThanOrEqualTo(256);
            assertThat(p.resource() + ":" + p.action()).isEqualTo(p.code());
            assertThat(p.action()).hasSizeLessThanOrEqualTo(32);   // permissions.action VARCHAR(32)
            assertThat(p.resource()).hasSizeLessThanOrEqualTo(64); // permissions.resource VARCHAR(64)
            assertThat(PermissionCode.fromCode(p.code())).contains(p);
        }
        assertThat(PermissionCode.fromCode("cars:manage")).isEmpty();
        assertThat(PermissionCode.fromCode(null)).isEmpty();
    }

    @Test
    @DisplayName("the Perm constants and the PermissionCode catalog list the same codes")
    void permConstantsMatchCatalog() throws IllegalAccessException {
        Set<String> constants = new TreeSet<>();
        for (Field f : Perm.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == String.class) {
                constants.add((String) f.get(null));
            }
        }
        Set<String> catalog = Arrays.stream(PermissionCode.values()).map(PermissionCode::code)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(constants).isEqualTo(catalog);
        for (PermissionCode p : PermissionCode.values()) {
            // enum constant name follows the code: rbac:roles:assign -> RBAC_ROLES_ASSIGN
            assertThat(p.name()).isEqualTo(p.code().replace(':', '_').replace('-', '_').toUpperCase());
        }
    }

    @Test
    @DisplayName("RBAC administration permissions are the rbac:* codes; only ADMIN (besides SUPER_ADMIN) has some")
    void rbacPermissions() {
        Set<PermissionCode> rbac = Arrays.stream(PermissionCode.values()).filter(PermissionCode::isRbacAdministration)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(PermissionCode.class)));
        assertThat(rbac).extracting(PermissionCode::code).allMatch(c -> c.startsWith("rbac:"));
        for (RoleType role : EnumSet.of(RoleType.SALES, RoleType.INSPECTOR, RoleType.FINANCE, RoleType.STORE_MANAGER)) {
            assertThat(RolePermissions.of(role)).as(role.name()).doesNotContainAnyElementsOf(rbac);
        }
        // ADMIN keeps what it had: read, role assignment, scopes and ACLs — but not grants or ACL purge
        assertThat(RolePermissions.of(RoleType.ADMIN)).contains(PermissionCode.RBAC_READ,
                PermissionCode.RBAC_ROLES_ASSIGN, PermissionCode.RBAC_SCOPES_MANAGE, PermissionCode.RBAC_ACL_MANAGE)
                .doesNotContain(PermissionCode.RBAC_PERMISSIONS_GRANT, PermissionCode.RBAC_ACL_PURGE);
    }

    @Test
    @DisplayName("effective = union of the roles' permissions and catalog custom grants; unknown codes ignored")
    void effective() {
        Set<String> codes = RolePermissions.effective(List.of(RoleType.INSPECTOR, RoleType.FINANCE),
                List.of("inquiries:read", "made:up"));
        assertThat(codes).contains("inspections:create", "transactions:read", "inquiries:read")
                .doesNotContain("made:up", "sales:create");
        assertThat(RolePermissions.of(null)).isEmpty();
        assertThat(RolePermissions.grants(RoleType.FINANCE, PermissionCode.TRANSACTIONS_UPDATE)).isTrue();
        assertThat(RolePermissions.grants(RoleType.ADMIN, PermissionCode.TRANSACTIONS_UPDATE)).isFalse();
    }
}
