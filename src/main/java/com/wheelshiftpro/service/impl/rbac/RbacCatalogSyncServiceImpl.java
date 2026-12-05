package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.entity.rbac.EmployeePermission;
import com.wheelshiftpro.entity.rbac.Permission;
import com.wheelshiftpro.entity.rbac.Role;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.rbac.PermissionCode;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.repository.rbac.EmployeePermissionRepository;
import com.wheelshiftpro.repository.rbac.PermissionRepository;
import com.wheelshiftpro.repository.rbac.RoleRepository;
import com.wheelshiftpro.security.RolePermissions;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.rbac.RbacCatalogSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Keeps the RBAC tables equal to the code at every start (property
 * {@code wheelshift.rbac.sync-on-startup}, default {@code true}). Authorization never reads these tables —
 * {@code EmployeeUserDetails} builds authorities from the code matrix — so a failed sync only affects
 * listings and is logged, not fatal.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RbacCatalogSyncServiceImpl implements RbacCatalogSyncService, ApplicationRunner {

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final EmployeePermissionRepository employeePermissionRepository;
    private final AuditService auditService;
    private final PlatformTransactionManager transactionManager;

    @Value("${wheelshift.rbac.sync-on-startup:true}")
    private boolean syncOnStartup = true;

    @Override
    public void run(ApplicationArguments args) {
        if (!syncOnStartup) {
            log.info("RBAC catalog sync disabled (wheelshift.rbac.sync-on-startup=false)");
            return;
        }
        try {
            SyncReport report = new TransactionTemplate(transactionManager).execute(status -> synchronize());
            if (report != null && report.changedAnything()) {
                log.info("RBAC catalog synchronised: {}", report);
            } else {
                log.info("RBAC catalog already in sync ({} permissions)", PermissionCode.values().length);
            }
        } catch (RuntimeException e) {
            log.error("RBAC catalog sync failed; authorization is unaffected (it uses the code matrix), "
                    + "but RBAC listings may be stale until the next start", e);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SyncReport synchronize() {
        List<String> created = new ArrayList<>();
        List<String> updated = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> createdRoles = new ArrayList<>();
        List<String> updatedRoles = new ArrayList<>();

        // 1. Upsert the catalog
        Map<String, Permission> byName = new HashMap<>();
        permissionRepository.findAll().forEach(p -> byName.put(p.getName(), p));
        for (PermissionCode code : PermissionCode.values()) {
            Permission row = byName.get(code.code());
            if (row == null) {
                row = permissionRepository.save(Permission.builder().name(code.code()).resource(code.resource())
                        .action(code.action()).description(code.description()).build());
                byName.put(code.code(), row);
                created.add(code.code());
            } else if (!Objects.equals(row.getResource(), code.resource())
                    || !Objects.equals(row.getAction(), code.action())
                    || !Objects.equals(row.getDescription(), code.description())) {
                row.setResource(code.resource());
                row.setAction(code.action());
                row.setDescription(code.description());
                permissionRepository.save(row);
                updated.add(code.code());
            }
        }

        // 2. Roles: one system row per RoleType, permissions exactly as in the matrix
        Map<RoleType, Role> roles = new HashMap<>();
        roleRepository.findAll().forEach(r -> roles.put(r.getName(), r));
        for (RoleType type : RoleType.values()) {
            Role existing = roles.get(type);
            if (existing == null) {
                existing = roleRepository.save(Role.builder().name(type).isSystem(true)
                        .description(type.name() + " (system role)").build());
                createdRoles.add(type.name());
            }
            Role role = existing;
            Set<String> wanted = RolePermissions.of(type).stream().map(PermissionCode::code)
                    .collect(Collectors.toCollection(TreeSet::new));
            Set<String> current = role.getPermissions().stream().map(Permission::getName)
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!wanted.equals(current)) {
                role.getPermissions().clear();
                wanted.forEach(name -> role.getPermissions().add(byName.get(name)));
                roleRepository.save(role);
                updatedRoles.add(type.name());
            }
        }

        // 3. Permission rows outside the catalog: drop their custom grants (logged + audited), then the rows
        int removedGrants = 0;
        Set<String> catalog = new HashSet<>();
        for (PermissionCode code : PermissionCode.values()) {
            catalog.add(code.code());
        }
        for (Permission row : new ArrayList<>(byName.values())) {
            if (catalog.contains(row.getName())) {
                continue;
            }
            List<EmployeePermission> grants = employeePermissionRepository.findByPermissionId(row.getId());
            for (EmployeePermission grant : grants) {
                Long employeeId = grant.getEmployee() != null ? grant.getEmployee().getId() : null;
                log.warn("Removing custom grant of '{}' from employee {}: the permission is not in the catalog",
                        row.getName(), employeeId);
                auditService.log(AuditCategory.EMPLOYEE, employeeId, "REVOKE_PERMISSION", AuditLevel.CRITICAL, null,
                        "Custom grant of '" + row.getName() + "' removed: permission no longer exists (catalog sync)");
            }
            if (!grants.isEmpty()) {
                employeePermissionRepository.deleteAll(grants);
                removedGrants += grants.size();
            }
            roles.values().forEach(r -> r.getPermissions().remove(row));
            permissionRepository.delete(row);
            removed.add(row.getName());
        }

        return new SyncReport(created, updated, removed, removedGrants, createdRoles, updatedRoles);
    }
}
