package com.wheelshiftpro.controller;

import com.wheelshiftpro.service.AllowedActionsService;
import java.math.BigDecimal;
import com.wheelshiftpro.dto.request.action.AssignEmployeeRequest;
import com.wheelshiftpro.dto.request.action.ConvertInquiryToReservationRequest;
import com.wheelshiftpro.dto.request.action.StatusUpdateRequest;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.dto.response.InquiryStatisticsResponse;
import com.wheelshiftpro.dto.request.InquiryRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.InquiryResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.service.InquiryService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/inquiries")
@RequiredArgsConstructor
@Tag(name = "Inquiry Management", description = "APIs for managing customer inquiries")
public class InquiryController {

    private final InquiryService inquiryService;
    private final AllowedActionsService allowedActionsService;

    @PostMapping
    @Operation(summary = "Create a new inquiry", description = "Creates a new customer inquiry")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_WRITE + "')")
    public ResponseEntity<ApiResponse<InquiryResponse>> createInquiry(
            @Valid @RequestBody InquiryRequest request) {
        InquiryResponse response = inquiryService.createInquiry(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Inquiry created successfully", response));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an inquiry", description = "Updates an existing inquiry by ID")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_WRITE + "') or @recordAccess.canWrite('INQUIRY', #id)")
    public ResponseEntity<ApiResponse<InquiryResponse>> updateInquiry(
            @Parameter(description = "Inquiry ID") @PathVariable Long id,
            @Valid @RequestBody InquiryRequest request) {
        InquiryResponse response = inquiryService.updateInquiry(id, request);
        return ResponseEntity.ok(ApiResponse.success("Inquiry updated successfully", response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get inquiry by ID", description = "Retrieves a specific inquiry by its ID")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "') or @recordAccess.canRead('INQUIRY', #id)")
    public ResponseEntity<ApiResponse<InquiryResponse>> getInquiryById(
            @Parameter(description = "Inquiry ID") @PathVariable Long id) {
        InquiryResponse response = inquiryService.getInquiryById(id);
        response.setAllowedActions(allowedActionsService.forInquiry(response));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @Operation(summary = "Get all inquiries", description = "Retrieves all inquiries with pagination")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<InquiryResponse>>> getAllInquiries(
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<InquiryResponse> response = inquiryService.getAllInquiries(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an inquiry", description = "Deletes an inquiry by ID")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_DELETE + "')")
    public ResponseEntity<ApiResponse<Void>> deleteInquiry(
            @Parameter(description = "Inquiry ID") @PathVariable Long id) {
        inquiryService.deleteInquiry(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Inquiry deleted successfully", null));
    }

    @GetMapping("/search")
    @Operation(summary = "Search inquiries", description = "Search inquiries with multiple filter criteria")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<InquiryResponse>>> searchInquiries(
            @Parameter(description = "Client ID filter") @RequestParam(required = false) Long clientId,
            @Parameter(description = "Inquiry status filter") @RequestParam(required = false) InquiryStatus status,
            @Parameter(description = "Assigned employee ID filter (\"my leads\")") @RequestParam(required = false) Long assignedEmployeeId,
            @Parameter(description = "Open or in-progress inquiries with a follow-up date on or before this day") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate followUpBy,
            @Parameter(description = "Start date filter") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @Parameter(description = "End date filter") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<InquiryResponse> response = inquiryService.searchInquiries(clientId, status, assignedEmployeeId, followUpBy, startDate, endDate, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/status/{status}")
    @Operation(summary = "Get inquiries by status", description = "Retrieves all inquiries with a specific status")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<InquiryResponse>>> getInquiriesByStatus(
            @Parameter(description = "Inquiry status") @PathVariable InquiryStatus status,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<InquiryResponse> response = inquiryService.getInquiriesByStatus(status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/client/{clientId}")
    @Operation(summary = "Get inquiries by client", description = "Retrieves all inquiries for a specific client")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<InquiryResponse>>> getInquiriesByClient(
            @Parameter(description = "Client ID") @PathVariable Long clientId,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<InquiryResponse> response = inquiryService.getInquiriesByClient(clientId, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PutMapping("/{id}/status")
    @Operation(summary = "Update inquiry status", description = "Updates the status of an inquiry")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_WRITE + "')")
    public ResponseEntity<ApiResponse<Void>> updateInquiryStatus(
            @Parameter(description = "Inquiry ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) StatusUpdateRequest<InquiryStatus> body,
            @Parameter(description = "Deprecated: send {\"status\": …} in the JSON body", deprecated = true) @RequestParam(required = false) InquiryStatus status) {
        InquiryStatus newStatus = ActionParams.require(body, StatusUpdateRequest::getStatus, status, "status");
        inquiryService.updateInquiryStatus(id, newStatus);
        return ResponseEntity.ok(ApiResponse.<Void>success("Inquiry status updated successfully", null));
    }

    @PostMapping("/{id}/convert-to-reservation")
    @Operation(summary = "Convert to reservation", description = "Converts an inquiry to a reservation")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_CONVERT + "')")
    public ResponseEntity<ApiResponse<ReservationResponse>> convertToReservation(
            @Parameter(description = "Inquiry ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) ConvertInquiryToReservationRequest body,
            @Parameter(description = "Deprecated: ignored; the vehicle is taken from the inquiry", deprecated = true) @RequestParam(required = false) Long carId,
            @Parameter(description = "Deprecated: send {\"depositAmount\": …} in the JSON body", deprecated = true) @RequestParam(required = false) BigDecimal depositAmount) {
        BigDecimal deposit = ActionParams.require(body, ConvertInquiryToReservationRequest::getDepositAmount,
                depositAmount, "depositAmount");
        ReservationResponse response = inquiryService.convertToReservation(id, deposit,
                body != null ? body.getExpiryDate() : null,
                body != null ? body.getNotes() : null);
        return ResponseEntity.ok(ApiResponse.success("Inquiry converted to reservation successfully", response));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Get inquiry statistics", description = "Retrieves inquiry statistics by status")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_READ + "')")
    public ResponseEntity<ApiResponse<InquiryStatisticsResponse>> getInquiryStatistics() {
        InquiryStatisticsResponse statistics = inquiryService.getInquiryStatistics();
        return ResponseEntity.ok(ApiResponse.success(statistics));
    }

    @PutMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('" + Perm.INQUIRIES_ASSIGN + "')")
    @Operation(summary = "Assign inquiry to employee", description = "Assigns an inquiry to an employee")
    public ResponseEntity<ApiResponse<InquiryResponse>> assignInquiry(
            @Parameter(description = "Inquiry ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) AssignEmployeeRequest body,
            @Parameter(description = "Deprecated: send {\"employeeId\": …} in the JSON body", deprecated = true) @RequestParam(required = false) Long employeeId) {
        InquiryResponse response = inquiryService.assignInquiry(id,
                ActionParams.require(body, AssignEmployeeRequest::getEmployeeId, employeeId, "employeeId"));
        return ResponseEntity.ok(ApiResponse.success("Inquiry assigned successfully", response));
    }
}
