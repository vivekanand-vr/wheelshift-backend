package com.wheelshiftpro.dto.response;

import java.time.LocalDate;
import com.wheelshiftpro.enums.InquiryStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * DTO for inquiry response.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InquiryResponse {

    private Long id;
    private Long carId;
    private String carVin;
    private Long motorcycleId;
    private String motorcycleVin;
    /** Make, model, price, photo … of the linked vehicle; null without one. */
    private VehicleSummaryResponse vehicle;
    private Long clientId;
    private String clientName;
    private String clientEmail;
    private Long assignedEmployeeId;
    private String assignedEmployeeName;
    private String inquiryType;
    private String message;
    private InquiryStatus status;
    private String response;
    /** When the response text was last written. */
    private LocalDateTime responseDate;
    private LocalDate followUpDate;
    private List<String> attachmentFileIds;
    private List<String> attachmentFileUrls;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * Actions the current employee may perform on this record (detail endpoint only; omitted in
     * lists). See {@code AllowedActionsService} for the vocabulary, e.g. {@code CHANGE_STATUS:MAINTENANCE}.
     */
    private List<String> allowedActions;
}
