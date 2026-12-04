package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.VehicleMovementResponse;
import com.wheelshiftpro.entity.CarMovement;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.MotorcycleMovement;
import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.CarMovementRepository;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.MotorcycleMovementRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VehicleMovementServiceImplTest {

    @Mock CarRepository carRepository;
    @Mock MotorcycleRepository motorcycleRepository;
    @Mock CarMovementRepository carMovementRepository;
    @Mock MotorcycleMovementRepository motorcycleMovementRepository;

    @InjectMocks VehicleMovementServiceImpl service;

    private static StorageLocation location(long id, String name) {
        StorageLocation l = new StorageLocation();
        l.setId(id);
        l.setName(name);
        return l;
    }

    @Test
    @DisplayName("car movements are mapped newest-first with location and employee names")
    void carMovements() {
        Employee mover = Employee.builder().name("Ravi").build();
        mover.setId(4L);
        CarMovement first = CarMovement.builder()
                .id(1L).fromLocation(null).toLocation(location(1, "Main Yard"))
                .movedAt(LocalDateTime.of(2026, 1, 1, 9, 0)).movedBy(null).build();
        CarMovement second = CarMovement.builder()
                .id(2L).fromLocation(location(1, "Main Yard")).toLocation(location(2, "Showroom"))
                .movedAt(LocalDateTime.of(2026, 2, 1, 9, 0)).movedBy(mover).build();

        PageRequest expected = PageRequest.of(0, 20, Sort.by("movedAt").descending());
        when(carRepository.existsById(5L)).thenReturn(true);
        when(carMovementRepository.findByCarId(eq(5L), eq(expected)))
                .thenReturn(new PageImpl<>(List.of(second, first), expected, 2));

        PageResponse<VehicleMovementResponse> page = service.getCarMovements(5L, 0, 20);

        assertThat(page.getTotalElements()).isEqualTo(2);
        VehicleMovementResponse latest = page.getContent().get(0);
        assertThat(latest.getVehicleType()).isEqualTo(VehicleType.CAR);
        assertThat(latest.getFromLocationName()).isEqualTo("Main Yard");
        assertThat(latest.getToLocationName()).isEqualTo("Showroom");
        assertThat(latest.getMovedByName()).isEqualTo("Ravi");
        VehicleMovementResponse initial = page.getContent().get(1);
        assertThat(initial.getFromLocationId()).isNull();
        assertThat(initial.getMovedById()).isNull();
    }

    @Test
    @DisplayName("motorcycle movements include notes")
    void motorcycleMovements() {
        MotorcycleMovement m = MotorcycleMovement.builder()
                .id(1L).toLocation(location(2, "Showroom")).movedAt(LocalDateTime.now()).notes("For weekend display")
                .build();
        PageRequest expected = PageRequest.of(0, 20, Sort.by("movedAt").descending());
        when(motorcycleRepository.existsById(3L)).thenReturn(true);
        when(motorcycleMovementRepository.findByMotorcycleId(eq(3L), eq(expected)))
                .thenReturn(new PageImpl<>(List.of(m), expected, 1));

        VehicleMovementResponse response = service.getMotorcycleMovements(3L, 0, 20).getContent().get(0);

        assertThat(response.getVehicleType()).isEqualTo(VehicleType.MOTORCYCLE);
        assertThat(response.getNotes()).isEqualTo("For weekend display");
    }

    @Test
    @DisplayName("unknown vehicle → 404")
    void unknownVehicle() {
        when(carRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> service.getCarMovements(99L, 0, 20))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
