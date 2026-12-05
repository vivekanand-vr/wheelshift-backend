package com.wheelshiftpro.dto.response.rbac;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A catalog permission ({@code resource:action}). {@code id} is the database row id, used to grant and
 * revoke it as a custom permission (the code works too).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PermissionResponse {

    private Long id;
    private String resource;
    private String action;
    /** The permission code, e.g. {@code cars:write} — what endpoints check and {@code /auth/me} returns */
    private String name;
    /** The module the permission belongs to, e.g. {@code Vehicles} */
    private String group;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
