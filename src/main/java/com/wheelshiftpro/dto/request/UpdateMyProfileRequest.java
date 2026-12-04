package com.wheelshiftpro.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of {@code PUT /api/v1/auth/me/profile}: the fields an employee may change themselves.
 * Email, position, department, roles and status are managed by administrators.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateMyProfileRequest {

    @NotBlank(message = "Name is required")
    @Size(max = 128, message = "Name must not exceed 128 characters")
    private String name;

    @Size(max = 32, message = "Phone must not exceed 32 characters")
    private String phone;

    /** File ID of an uploaded IMAGE; null removes the profile picture. */
    @Size(max = 64, message = "Profile image ID must not exceed 64 characters")
    private String profileImageId;
}
