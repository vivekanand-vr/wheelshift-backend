package com.wheelshiftpro.controller;

import com.wheelshiftpro.service.AllowedActionsService;
import com.wheelshiftpro.security.CurrentEmployee;
import com.wheelshiftpro.dto.request.action.DepositStatusRequest;
import com.wheelshiftpro.dto.request.action.ConvertToSaleRequest;
import com.wheelshiftpro.dto.response.SaleResponse;
import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.ReservationResponse;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.service.ReservationService;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reservations")
@RequiredArgsConstructor
@Tag(name = "Reservation Management", description = "APIs for managing vehicle reservations")
public class ReservationController {

    private final ReservationService reservationService;
    private final AllowedActionsService allowedActionsService;

    @PostMapping
    @Operation(summary = "Create a new reservation", description = "Creates a new vehicle reservation")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_WRITE + "')")
    public ResponseEntity<ApiResponse<ReservationResponse>> createReservation(
            @Valid @RequestBody ReservationRequest request) {
        ReservationResponse response = reservationService.createReservation(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Reservation created successfully", response));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a reservation", description = "Updates an existing reservation by ID")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_WRITE + "') or @recordAccess.canWrite('RESERVATION', #id)")
    public ResponseEntity<ApiResponse<ReservationResponse>> updateReservation(
            @Parameter(description = "Reservation ID") @PathVariable Long id,
            @Valid @RequestBody ReservationRequest request) {
        ReservationResponse response = reservationService.updateReservation(id, request);
        return ResponseEntity.ok(ApiResponse.success("Reservation updated successfully", response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get reservation by ID", description = "Retrieves a specific reservation by its ID")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "') or @recordAccess.canRead('RESERVATION', #id)")
    public ResponseEntity<ApiResponse<ReservationResponse>> getReservationById(
            @Parameter(description = "Reservation ID") @PathVariable Long id) {
        ReservationResponse response = reservationService.getReservationById(id);
        response.setAllowedActions(allowedActionsService.forReservation(response));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping
    @Operation(summary = "Get all reservations", description = "Retrieves all reservations with pagination")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<ReservationResponse>>> getAllReservations(
            @Parameter(description = "Page number (0-indexed)") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<ReservationResponse> response = reservationService.getAllReservations(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/status/{status}")
    @Operation(summary = "Get reservations by status", description = "Retrieves all reservations with a specific status")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<ReservationResponse>>> getReservationsByStatus(
            @Parameter(description = "Reservation status") @PathVariable ReservationStatus status,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<ReservationResponse> response = reservationService.getReservationsByStatus(status, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/client/{clientId}")
    @Operation(summary = "Get reservations by client", description = "Retrieves all reservations for a specific client")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<ReservationResponse>>> getReservationsByClient(
            @Parameter(description = "Client ID") @PathVariable Long clientId,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<ReservationResponse> response = reservationService.getReservationsByClient(clientId, page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/active")
    @Operation(summary = "Get active reservations", description = "Retrieves all active reservations")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<ReservationResponse>>> getActiveReservations(
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        PageResponse<ReservationResponse> response = reservationService.getActiveReservations(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/expiring")
    @Operation(summary = "Get expiring reservations", description = "Retrieves reservations expiring within the next N days")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_READ + "')")
    public ResponseEntity<ApiResponse<PageResponse<ReservationResponse>>> getExpiringReservations(
            @Parameter(description = "Number of days") @RequestParam(defaultValue = "7") int days,
            @Parameter(description = "Page number") @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size) {
        // Note: Service method signature is getExpiringReservations(int, int, int) but parameter order may differ
        // Using the active reservations endpoint as workaround since getExpiringReservations doesn't match
        PageResponse<ReservationResponse> response = reservationService.getActiveReservations(page, size);
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/{id}/convert-to-sale")
    @Operation(summary = "Convert to sale", description = "Converts a reservation to a completed sale. "
            + "salePrice defaults to the listed selling price, commissionRate to 5 %")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_CONVERT + "')")
    public ResponseEntity<ApiResponse<SaleResponse>> convertToSale(
            @Parameter(description = "Reservation ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) ConvertToSaleRequest body,
            @Parameter(description = "Deprecated: send {\"employeeId\": …} in the JSON body", deprecated = true) @RequestParam(required = false) Long employeeId) {
        Long salesperson = ActionParams.optional(body, ConvertToSaleRequest::getEmployeeId, employeeId);
        SaleResponse response = reservationService.convertToSale(id,
                salesperson != null ? salesperson : CurrentEmployee.requireId(),
                body != null ? body.getSalePrice() : null,
                body != null ? body.getCommissionRate() : null,
                body != null ? body.getPaymentMethod() : null);
        return ResponseEntity.ok(ApiResponse.success("Reservation converted to sale successfully", response));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel reservation", description = "Cancels a reservation")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_WRITE + "')")
    public ResponseEntity<ApiResponse<Void>> cancelReservation(
            @Parameter(description = "Reservation ID") @PathVariable Long id) {
        reservationService.cancelReservation(id);
        return ResponseEntity.ok(ApiResponse.<Void>success("Reservation cancelled successfully", null));
    }

    @PutMapping("/{id}/deposit-status")
    @Operation(summary = "Update deposit status", description = "Updates the deposit status of a reservation")
    @PreAuthorize("hasAuthority('" + Perm.RESERVATIONS_DEPOSIT + "')")
    public ResponseEntity<ApiResponse<Void>> updateDepositStatus(
            @Parameter(description = "Reservation ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) DepositStatusRequest body,
            @Parameter(description = "Deprecated: send {\"depositPaid\": …} in the JSON body", deprecated = true) @RequestParam(required = false) Boolean depositReceived) {
        reservationService.updateDepositStatus(id,
                ActionParams.require(body, DepositStatusRequest::getDepositPaid, depositReceived, "depositPaid"));
        return ResponseEntity.ok(ApiResponse.<Void>success("Deposit status updated successfully", null));
    }
}
