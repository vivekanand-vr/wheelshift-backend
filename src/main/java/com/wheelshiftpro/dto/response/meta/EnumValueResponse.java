package com.wheelshiftpro.dto.response.meta;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One enum constant: the wire {@code value} and a default English display {@code label}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EnumValueResponse {
    private String value;
    private String label;
}
