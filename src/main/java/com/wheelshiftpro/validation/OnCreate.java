package com.wheelshiftpro.validation;

import jakarta.validation.groups.Default;

/**
 * Validation group for CREATE operations: {@code @Validated(OnCreate.class)} runs the create-only checks
 * (e.g. {@code @NotNull(groups = OnCreate.class)} for required fields) <b>and</b> every constraint of the
 * {@link Default} group (sizes, ranges, formats), because this group extends {@code Default}.
 *
 * <p>Updates validate with {@code @Valid} (the {@code Default} group only), so the create-only required-field
 * checks do not apply to partial updates.
 *
 * Example usage:
 * {@code @NotNull(groups = OnCreate.class, message = "Field is required for creation")}
 */
public interface OnCreate extends Default {
}
