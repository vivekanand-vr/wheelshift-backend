package com.wheelshiftpro.dto.request.action;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of {@code PUT /inquiries/{id}/assign} and {@code PUT /tasks/{id}/assign}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AssignEmployeeRequest {

    @NotNull(message = "Employee ID is required")
    private Long employeeId;
}
