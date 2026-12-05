package com.wheelshiftpro.service.rbac;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ForbiddenException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.security.EmployeeUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;

/**
 * Rules for who may change whose access (roles, custom permissions, data scopes, ACL grants). Called by
 * the RBAC services before every write, after the endpoint's permission check has passed.
 *
 * <table>
 *   <caption>Rules and error codes</caption>
 *   <tr><td>Nobody changes their own roles, custom permissions, data scopes or ACL grants</td>
 *       <td>403 {@value #SELF_MODIFICATION_FORBIDDEN}</td></tr>
 *   <tr><td>Only SUPER_ADMIN changes a SUPER_ADMIN's roles, permissions, scopes or ACLs</td>
 *       <td>403 {@value #SUPER_ADMIN_PROTECTED}</td></tr>
 *   <tr><td>Only SUPER_ADMIN assigns or removes the SUPER_ADMIN and ADMIN roles</td>
 *       <td>403 {@value #PRIVILEGED_ROLE_FORBIDDEN}</td></tr>
 *   <tr><td>Only SUPER_ADMIN grants RBAC administration permissions ({@code rbac:*})</td>
 *       <td>403 {@value #RBAC_PERMISSION_GRANT_FORBIDDEN}</td></tr>
 *   <tr><td>Anyone else grants only permissions they hold themselves</td>
 *       <td>403 {@value #PERMISSION_NOT_HELD}</td></tr>
 *   <tr><td>The last SUPER_ADMIN keeps the role</td><td>409 {@value #LAST_SUPER_ADMIN}</td></tr>
 * </table>
 *
 * <p>The acting employee is the authenticated principal; without one the call fails with 401.
 */
@Component
@RequiredArgsConstructor
public class RbacAdministrationGuard {

    public static final String SELF_MODIFICATION_FORBIDDEN = "SELF_MODIFICATION_FORBIDDEN";
    public static final String SUPER_ADMIN_PROTECTED = "SUPER_ADMIN_PROTECTED";
    public static final String PRIVILEGED_ROLE_FORBIDDEN = "PRIVILEGED_ROLE_FORBIDDEN";
    public static final String RBAC_PERMISSION_GRANT_FORBIDDEN = "RBAC_PERMISSION_GRANT_FORBIDDEN";
    public static final String PERMISSION_NOT_HELD = "PERMISSION_NOT_HELD";
    public static final String LAST_SUPER_ADMIN = "LAST_SUPER_ADMIN";

    private static final String ROLE_SUPER_ADMIN = "ROLE_" + RoleType.SUPER_ADMIN.name();
    private static final Set<RoleType> PRIVILEGED_ROLES = Set.of(RoleType.SUPER_ADMIN, RoleType.ADMIN);

    private final EmployeeRepository employeeRepository;

    /** @return the acting employee's id (401 when nobody is authenticated) */
    public Long actorId() {
        return CurrentEmployee.requireId();
    }

    /** @return true when the acting employee holds the SUPER_ADMIN role */
    public boolean actorIsSuperAdmin() {
        return CurrentEmployee.require().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ROLE_SUPER_ADMIN::equals);
    }

    /** @return true when the acting employee holds {@code role} */
    public boolean actorHasRole(RoleType role) {
        String authority = "ROLE_" + role.name();
        return CurrentEmployee.require().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(authority::equals);
    }

    /**
     * The acting employee may change {@code target}'s access: it is someone else, and not a SUPER_ADMIN
     * unless the actor is one too.
     *
     * @param what what is being changed, for the error message ("roles", "data scopes", ...)
     */
    public void assertMayModify(Employee target, String what) {
        EmployeeUserDetails actor = CurrentEmployee.require();
        if (Objects.equals(actor.getId(), target.getId())) {
            throw new ForbiddenException("You cannot change your own " + what, SELF_MODIFICATION_FORBIDDEN);
        }
        if (isSuperAdmin(target) && !actorIsSuperAdmin()) {
            throw new ForbiddenException("Only a SUPER_ADMIN can change the " + what + " of a SUPER_ADMIN",
                    SUPER_ADMIN_PROTECTED);
        }
    }

    /** Only SUPER_ADMIN may assign or remove the SUPER_ADMIN and ADMIN roles. */
    public void assertMayManageRole(RoleType role) {
        if (PRIVILEGED_ROLES.contains(role) && !actorIsSuperAdmin()) {
            throw new ForbiddenException("Only a SUPER_ADMIN can assign or remove the " + role + " role",
                    PRIVILEGED_ROLE_FORBIDDEN);
        }
    }

    /**
     * A SUPER_ADMIN may grant any catalog permission. Anyone else may grant only permissions they hold
     * themselves, and never an RBAC administration permission ({@code rbac:*}).
     */
    public void assertMayGrant(PermissionCode permission) {
        if (actorIsSuperAdmin()) {
            return;
        }
        if (permission.isRbacAdministration()) {
            throw new ForbiddenException("Only a SUPER_ADMIN can grant RBAC administration permissions ("
                    + permission.code() + ")", RBAC_PERMISSION_GRANT_FORBIDDEN);
        }
        boolean held = CurrentEmployee.require().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(permission.code()::equals);
        if (!held) {
            throw new ForbiddenException("You can only grant permissions you hold yourself ("
                    + permission.code() + ")", PERMISSION_NOT_HELD);
        }
    }

    /** 409 when removing SUPER_ADMIN from {@code target} would leave no SUPER_ADMIN at all. */
    public void assertNotLastSuperAdmin(Employee target, RoleType roleBeingRemoved) {
        if (roleBeingRemoved == RoleType.SUPER_ADMIN && isSuperAdmin(target)
                && employeeRepository.countByRolesName(RoleType.SUPER_ADMIN) <= 1) {
            throw new BusinessException("The last SUPER_ADMIN cannot lose the role", LAST_SUPER_ADMIN);
        }
    }

    public static boolean isSuperAdmin(Employee employee) {
        return employee.getRoles() != null
                && employee.getRoles().stream().anyMatch(r -> r.getName() == RoleType.SUPER_ADMIN);
    }
}
