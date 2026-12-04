package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.response.CarResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.VehicleMovementResponse;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.exception.GlobalExceptionHandler;
import com.wheelshiftpro.service.AllowedActionsService;
import com.wheelshiftpro.service.CarService;
import com.wheelshiftpro.service.VehicleMovementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-level checks for G11 (JSON bodies with deprecated query-param fallback), G12 (allowedActions
 * on detail) and G13 (movement history) on CarController. Security annotations are not active in a
 * standalone MockMvc setup; role checks are covered elsewhere.
 */
@ExtendWith(MockitoExtension.class)
class CarControllerActionsTest {

    @Mock CarService carService;
    @Mock AllowedActionsService allowedActionsService;
    @Mock VehicleMovementService vehicleMovementService;

    @InjectMocks CarController carController;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(carController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("status via JSON body")
    void statusViaBody() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk());

        verify(carService).updateCarStatus(5L, CarStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("status via deprecated query param, no body")
    void statusViaLegacyParam() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status").param("status", "AVAILABLE"))
                .andExpect(status().isOk());

        verify(carService).updateCarStatus(5L, CarStatus.AVAILABLE);
    }

    @Test
    @DisplayName("body wins over query param")
    void bodyWins() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status")
                        .param("status", "AVAILABLE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"MAINTENANCE\"}"))
                .andExpect(status().isOk());

        verify(carService).updateCarStatus(5L, CarStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("neither body nor param → 400")
    void missingStatus() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status"))
                .andExpect(status().isBadRequest());

        verify(carService, never()).updateCarStatus(anyLong(), any());
    }

    @Test
    @DisplayName("body without the required field → 422 with field error")
    void bodyMissingField() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].field").value("status"));
    }

    @Test
    @DisplayName("malformed body / invalid enum → 400 MALFORMED_REQUEST (was 500)")
    void malformedBody() throws Exception {
        mockMvc.perform(put("/api/v1/cars/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"FLYING\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        mockMvc.perform(put("/api/v1/cars/5/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("move via JSON body")
    void moveViaBody() throws Exception {
        mockMvc.perform(post("/api/v1/cars/5/move")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locationId\":3}"))
                .andExpect(status().isOk());

        verify(carService).moveCarToLocation(5L, 3L);
    }

    @Test
    @DisplayName("detail response carries allowedActions")
    void detailHasAllowedActions() throws Exception {
        CarResponse car = CarResponse.builder().id(5L).status(CarStatus.AVAILABLE).build();
        when(carService.getCarById(5L)).thenReturn(car);
        when(allowedActionsService.forCar(car)).thenReturn(List.of("EDIT", "MOVE"));

        mockMvc.perform(get("/api/v1/cars/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowedActions[0]").value("EDIT"))
                .andExpect(jsonPath("$.data.allowedActions[1]").value("MOVE"));
    }

    @Test
    @DisplayName("movement history endpoint")
    void movements() throws Exception {
        PageResponse<VehicleMovementResponse> page = PageResponse.<VehicleMovementResponse>builder()
                .content(List.of(VehicleMovementResponse.builder().id(1L).toLocationName("Main Yard").build()))
                .pageNumber(0).pageSize(20).totalElements(1).totalPages(1).first(true).last(true)
                .build();
        when(vehicleMovementService.getCarMovements(5L, 0, 20)).thenReturn(page);

        mockMvc.perform(get("/api/v1/cars/5/movements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].toLocationName").value("Main Yard"));
    }
}
