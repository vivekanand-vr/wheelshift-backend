package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.repository.StorageLocationRepository;
import com.wheelshiftpro.service.StorageLocationOccupancy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** The single rule for storage-location counts (issue 007), applied with atomic SQL (issue 018). */
class StorageLocationOccupancyTest {

    /** The atomic UPDATEs succeed (1 row) unless a test stubs them otherwise. */
    private final StorageLocationRepository repository = mock(StorageLocationRepository.class,
            invocation -> invocation.getMethod().getReturnType() == int.class ? 1
                    : RETURNS_DEFAULTS.answer(invocation));

    private static StorageLocation location(int capacity, int cars, int motorcycles) {
        StorageLocation l = new StorageLocation();
        l.setTotalCapacity(capacity);
        l.setCurrentCarCount(cars);
        l.setCurrentMotorcycleCount(motorcycles);
        return l;
    }

    @Test
    @DisplayName("in stock = every status except SOLD (and EXPORTED for motorcycles)")
    void inStockRule() {
        assertThat(StorageLocationOccupancy.occupiesSlot(CarStatus.AVAILABLE)).isTrue();
        assertThat(StorageLocationOccupancy.occupiesSlot(CarStatus.MAINTENANCE)).isTrue();
        assertThat(StorageLocationOccupancy.occupiesSlot(CarStatus.SOLD)).isFalse();
        assertThat(StorageLocationOccupancy.occupiesSlot(MotorcycleStatus.RESERVED)).isTrue();
        assertThat(StorageLocationOccupancy.occupiesSlot(MotorcycleStatus.SOLD)).isFalse();
        assertThat(StorageLocationOccupancy.occupiesSlot(MotorcycleStatus.EXPORTED)).isFalse();
    }

    @Test
    @DisplayName("occupy counts cars and motorcycles separately against one capacity")
    void occupy() {
        StorageLocation l = location(3, 1, 1);

        StorageLocationOccupancy.occupy(repository, l, VehicleType.MOTORCYCLE);

        assertThat(l.getCurrentMotorcycleCount()).isEqualTo(2);
        assertThatThrownBy(() -> StorageLocationOccupancy.occupy(repository, l, VehicleType.CAR))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", "LOCATION_FULL");
        assertThat(l.getCurrentCarCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("release never goes below zero; a null location is ignored")
    void release() {
        StorageLocation l = location(3, 0, 1);

        StorageLocationOccupancy.release(repository, l, VehicleType.CAR);
        StorageLocationOccupancy.release(repository, l, VehicleType.MOTORCYCLE);

        assertThat(l.getCurrentCarCount()).isZero();
        assertThat(l.getCurrentMotorcycleCount()).isZero();

        StorageLocationOccupancy.release(repository, null, VehicleType.CAR);
        StorageLocationOccupancy.occupy(repository, null, VehicleType.CAR);
    }

    @Test
    @DisplayName("scenario: create, move, sale and sale delete keep the counts equal to the vehicles in stock")
    void scenario() {
        StorageLocation a = location(2, 0, 0);
        StorageLocation b = location(2, 0, 0);

        StorageLocationOccupancy.occupy(repository, a, VehicleType.MOTORCYCLE);   // M1 created at A
        StorageLocationOccupancy.occupy(repository, a, VehicleType.MOTORCYCLE);   // M2 created at A
        StorageLocationOccupancy.release(repository, a, VehicleType.MOTORCYCLE);  // M1 sold
        StorageLocationOccupancy.occupy(repository, a, VehicleType.CAR);          // A has room again
        StorageLocationOccupancy.occupy(repository, b, VehicleType.MOTORCYCLE);   // M2 moved A -> B
        StorageLocationOccupancy.release(repository, a, VehicleType.MOTORCYCLE);
        StorageLocationOccupancy.occupy(repository, a, VehicleType.MOTORCYCLE);   // M1's sale deleted

        assertThat(a.getCurrentVehicleCount()).isEqualTo(2);
        assertThat(b.getCurrentVehicleCount()).isEqualTo(1);
        verify(repository, never()).delete(any(StorageLocation.class));
    }

    @Test
    @DisplayName("counts change through the atomic UPDATEs only; the entity is never saved")
    void atomicStatements() {
        StorageLocation l = location(3, 0, 0);
        l.setId(7L);

        StorageLocationOccupancy.occupy(repository, l, VehicleType.CAR);
        StorageLocationOccupancy.occupy(repository, l, VehicleType.MOTORCYCLE);
        StorageLocationOccupancy.release(repository, l, VehicleType.CAR);
        StorageLocationOccupancy.release(repository, l, VehicleType.MOTORCYCLE);

        verify(repository).occupyCarSlot(7L);
        verify(repository).occupyMotorcycleSlot(7L);
        verify(repository).releaseCarSlot(7L);
        verify(repository).releaseMotorcycleSlot(7L);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("a concurrent request took the last slot: the atomic UPDATE changes no row → 409 LOCATION_FULL")
    void lostRace() {
        StorageLocation l = location(2, 1, 0); // looks free in memory
        l.setId(7L);
        when(repository.occupyCarSlot(7L)).thenReturn(0);

        assertThatThrownBy(() -> StorageLocationOccupancy.occupy(repository, l, VehicleType.CAR))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", "LOCATION_FULL");
        assertThat(l.getCurrentCarCount()).isEqualTo(1);
    }
}
