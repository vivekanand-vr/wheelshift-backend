package com.wheelshiftpro.dto.request;

import java.time.LocalDate;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.validation.VehicleIdRequired;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * DTO for creating or updating an inquiry.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@VehicleIdRequired
public class InquiryRequest {

    private Long carId;
    private Long motorcycleId;

    @NotNull(message = "Client ID is required")
    private Long clientId;

    private Long assignedEmployeeId;

    @Size(max = 64, message = "Inquiry type must not exceed 64 characters")
    private String inquiryType;

    private String message;

    private InquiryStatus status;

    private String response;

    /** Next planned contact with the client. On update, null leaves it unchanged. */
    private LocalDate followUpDate;

    private List<String> attachmentFileIds;
}
