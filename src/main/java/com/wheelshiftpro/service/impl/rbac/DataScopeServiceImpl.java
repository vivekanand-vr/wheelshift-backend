package com.wheelshiftpro.service.impl.rbac;

import com.wheelshiftpro.dto.request.rbac.DataScopeRequest;
import com.wheelshiftpro.dto.response.rbac.DataScopeResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.rbac.EmployeeDataScope;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.InvalidRequestException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.repository.rbac.EmployeeDataScopeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.notifications.NotificationEventHelper;
import com.wheelshiftpro.service.rbac.DataScopeService;
import com.wheelshiftpro.service.rbac.RbacAdministrationGuard;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Employee data scopes. Writes are guarded by {@link RbacAdministrationGuard} (nobody edits their own scopes,
 * only a SUPER_ADMIN edits a SUPER_ADMIN's) and values are validated per type:
 * LOCATION = id of an existing storage location, DEPARTMENT = non-blank text (trimmed),
 * ASSIGNMENT = {@code OWN}. Invalid values → 422 {@value #INVALID_SCOPE_VALUE}.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
public class DataScopeServiceImpl implements DataScopeService {

    private final EmployeeDataScopeRepository dataScopeRepository;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final NotificationEventHelper notificationEventHelper;
    private final StorageLocationRepository storageLocationRepository;
    private final RbacAdministrationGuard guard;

    public static final String INVALID_SCOPE_VALUE = "INVALID_SCOPE_VALUE";
    public static final String SCOPE_TYPE_VALUE_IMMUTABLE = "SCOPE_TYPE_VALUE_IMMUTABLE";
    public static final String ASSIGNMENT_OWN = "OWN";

    @Override
    public DataScopeResponse addScopeToEmployee(Long employeeId, DataScopeRequest request) {
        log.info("Adding scope {} to employee {}", request.getScopeType(), employeeId);

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        guard.assertMayModify(employee, "data scopes");
        String value = normalizeValue(request.getScopeType(), request.getScopeValue());

        // Check if scope already exists
        EmployeeDataScope existing = dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                employeeId, request.getScopeType(), value);

        if (existing != null) {
            throw new DuplicateResourceException(
                    "DataScope", request.getScopeType() + ":" + value, employeeId);
        }

        EmployeeDataScope scope = EmployeeDataScope.builder()
                .employee(employee)
                .scopeType(request.getScopeType())
                .scopeValue(value)
                .effect(request.getEffect())
                .description(request.getDescription())
                .build();

        scope = dataScopeRepository.save(scope);
        log.info("Scope added successfully with ID: {}", scope.getId());

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "CREATE_DATA_SCOPE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(),
                "Employee " + employeeId + " — " + request.getScopeType() + "=" + value + " (" + request.getEffect() + ")");

        notificationEventHelper.notifyEmployee(employeeId, NotificationEventType.DATA_SCOPE_CHANGED,
                "EmployeeDataScope", scope.getId(), java.util.Map.of(
                        "scopeType", request.getScopeType().name(),
                        "effect", request.getEffect().name()));

        return mapToResponse(scope);
    }

    @Override
    public DataScopeResponse updateScope(Long scopeId, DataScopeRequest request) {
        log.info("Updating scope with ID: {}", scopeId);

        EmployeeDataScope scope = dataScopeRepository.findById(scopeId)
                .orElseThrow(() -> new ResourceNotFoundException("EmployeeDataScope", "id", scopeId));
        guard.assertMayModify(scope.getEmployee(), "data scopes");
        if (request.getScopeType() != scope.getScopeType()
                || !normalizeValue(request.getScopeType(), request.getScopeValue()).equals(scope.getScopeValue())) {
            throw new InvalidRequestException("Only the effect and description of a scope can change; "
                    + "remove it and add a new one to change its type or value", SCOPE_TYPE_VALUE_IMMUTABLE);
        }

        scope.setEffect(request.getEffect());
        scope.setDescription(request.getDescription());
        scope = dataScopeRepository.save(scope);

        log.info("Scope updated successfully: {}", scopeId);

        auditService.log(AuditCategory.EMPLOYEE, scope.getEmployee().getId(), "UPDATE_DATA_SCOPE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(),
                "Scope " + scope.getScopeType() + " updated to effect " + scope.getEffect());

        return mapToResponse(scope);
    }

    @Override
    public void removeScopeFromEmployee(Long scopeId) {
        log.info("Removing scope with ID: {}", scopeId);

        EmployeeDataScope scope = dataScopeRepository.findById(scopeId)
                .orElseThrow(() -> new ResourceNotFoundException("EmployeeDataScope", "id", scopeId));
        guard.assertMayModify(scope.getEmployee(), "data scopes");

        Long employeeId = scope.getEmployee().getId();
        dataScopeRepository.delete(scope);
        log.info("Scope removed successfully: {}", scopeId);

        auditService.log(AuditCategory.EMPLOYEE, employeeId, "DELETE_DATA_SCOPE",
                AuditLevel.CRITICAL, resolveCurrentEmployee(),
                "Scope " + scope.getScopeType() + " removed from employee " + employeeId);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<DataScopeResponse> getScopesByEmployeeId(Long employeeId) {
        log.debug("Fetching scopes for employee ID: {}", employeeId);
        return dataScopeRepository.findByEmployeeId(employeeId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public DataScopeResponse getScopeById(Long scopeId) {
        log.debug("Fetching scope with ID: {}", scopeId);
        EmployeeDataScope scope = dataScopeRepository.findById(scopeId)
                .orElseThrow(() -> new ResourceNotFoundException("EmployeeDataScope", "id", scopeId));
        return mapToResponse(scope);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DataScopeResponse> getScopesByEmployeeIdAndType(Long employeeId, ScopeType scopeType) {
        log.debug("Fetching {} scopes for employee ID: {}", scopeType, employeeId);
        return dataScopeRepository.findByEmployeeIdAndScopeType(employeeId, scopeType).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasScope(Long employeeId, ScopeType scopeType, String scopeValue) {
        log.debug("Checking if employee {} has scope {}:{}", employeeId, scopeType, scopeValue);

        EmployeeDataScope scope = dataScopeRepository.findByEmployeeIdAndScopeTypeAndScopeValue(
                employeeId, scopeType, scopeValue);

        return scope != null && scope.getEffect() == ScopeEffect.INCLUDE;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> getLocationScopes(Long employeeId) {
        log.debug("Fetching location scopes for employee ID: {}", employeeId);
        return getScopeValues(employeeId, ScopeType.LOCATION, ScopeEffect.INCLUDE);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> getDepartmentScopes(Long employeeId) {
        log.debug("Fetching department scopes for employee ID: {}", employeeId);
        return getScopeValues(employeeId, ScopeType.DEPARTMENT, ScopeEffect.INCLUDE);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> getScopeValues(Long employeeId, ScopeType scopeType, ScopeEffect effect) {
        return dataScopeRepository.findByEmployeeIdAndScopeType(employeeId, scopeType).stream()
                .filter(scope -> scope.getEffect() == effect)
                .map(EmployeeDataScope::getScopeValue)
                .collect(Collectors.toSet());
    }

    /**
     * Canonical stored value: LOCATION → the id of an existing storage location ("3"), ASSIGNMENT → "OWN",
     * DEPARTMENT → the trimmed name.
     */
    private String normalizeValue(ScopeType type, String raw) {
        String value = raw == null ? "" : raw.trim();
        switch (type) {
            case LOCATION -> {
                long id;
                try {
                    id = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    throw new InvalidRequestException("A LOCATION scope value must be a storage-location id, got '"
                            + value + "'", INVALID_SCOPE_VALUE);
                }
                if (id <= 0 || !storageLocationRepository.existsById(id)) {
                    throw new InvalidRequestException("No storage location with id " + value, INVALID_SCOPE_VALUE);
                }
                return Long.toString(id);
            }
            case ASSIGNMENT -> {
                if (!ASSIGNMENT_OWN.equalsIgnoreCase(value)) {
                    throw new InvalidRequestException("An ASSIGNMENT scope value must be OWN, got '" + value + "'",
                            INVALID_SCOPE_VALUE);
                }
                return ASSIGNMENT_OWN;
            }
            case DEPARTMENT -> {
                if (value.isEmpty()) {
                    throw new InvalidRequestException("A DEPARTMENT scope value must name a department",
                            INVALID_SCOPE_VALUE);
                }
                return value;
            }
            default -> throw new InvalidRequestException("Unsupported scope type " + type, INVALID_SCOPE_VALUE);
        }
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    private DataScopeResponse mapToResponse(EmployeeDataScope scope) {
        return DataScopeResponse.builder()
                .id(scope.getId())
                .employeeId(scope.getEmployee().getId())
                .scopeType(scope.getScopeType())
                .scopeValue(scope.getScopeValue())
                .effect(scope.getEffect())
                .description(scope.getDescription())
                .createdAt(scope.getCreatedAt())
                .updatedAt(scope.getUpdatedAt())
                .build();
    }
}
