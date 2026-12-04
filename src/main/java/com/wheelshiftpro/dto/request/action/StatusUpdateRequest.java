package com.wheelshiftpro.dto.request.action;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Body of the {@code PUT …/{id}/status} endpoints, e.g. {@code {"status": "MAINTENANCE"}}.
 *
 * @param <S> the status enum of the resource
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StatusUpdateRequest<S extends Enum<S>> {

    @NotNull(message = "Status is required")
    private S status;
}
