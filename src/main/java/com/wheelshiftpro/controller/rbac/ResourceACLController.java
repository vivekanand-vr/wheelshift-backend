package com.wheelshiftpro.controller.rbac;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.request.rbac.ResourceACLRequest;
import com.wheelshiftpro.dto.response.rbac.ResourceACLResponse;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.security.Perm;
import com.wheelshiftpro.service.rbac.ResourceACLService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Controller for managing resource-level access control lists (ACLs)
 */
@RestController
@RequestMapping("/api/v1/rbac/acl")
@RequiredArgsConstructor
@Tag(name = "RBAC - ACL", description = "Resource access control list management endpoints")
public class ResourceACLController {

    private final ResourceACLService aclService;

    @GetMapping("/{resourceType}/{resourceId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_READ + "')")
    @Operation(summary = "Get ACL for resource", description = "Retrieve all ACL entries for a specific resource")
    public ResponseEntity<ApiResponse<List<ResourceACLResponse>>> getACLByResource(
            @PathVariable ResourceType resourceType,
            @PathVariable Long resourceId) {
        List<ResourceACLResponse> response = aclService.getACLByResource(resourceType, resourceId);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/{resourceType}/{resourceId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_ACL_MANAGE + "')")
    @Operation(summary = "Add ACL entry", description = "Grant an employee or role READ/WRITE/ADMIN on one existing record. Not to yourself or a role you hold; SUPER_ADMIN grants only as SUPER_ADMIN.")
    public ResponseEntity<ApiResponse<ResourceACLResponse>> addACL(
            @PathVariable ResourceType resourceType,
            @PathVariable Long resourceId,
            @Valid @RequestBody ResourceACLRequest request) {
        ResourceACLResponse response = aclService.addACL(resourceType, resourceId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Created successfully", response));
    }

    @DeleteMapping("/{aclId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_ACL_MANAGE + "')")
    @Operation(summary = "Remove ACL entry", description = "Remove an ACL entry (same rules as granting)")
    public ResponseEntity<ApiResponse<Void>> removeACL(@PathVariable Long aclId) {
        aclService.removeACL(aclId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }

    @DeleteMapping("/{resourceType}/{resourceId}")
    @PreAuthorize("hasAuthority('" + Perm.RBAC_ACL_PURGE + "')")
    @Operation(summary = "Remove all ACL for resource", description = "Remove all ACL entries for a resource (rbac:acl:purge — SUPER_ADMIN)")
    public ResponseEntity<ApiResponse<Void>> removeAllACLForResource(
            @PathVariable ResourceType resourceType,
            @PathVariable Long resourceId) {
        aclService.removeAllACLForResource(resourceType, resourceId);
        return ResponseEntity.ok(ApiResponse.<Void>success("Deleted successfully", null));
    }
}
