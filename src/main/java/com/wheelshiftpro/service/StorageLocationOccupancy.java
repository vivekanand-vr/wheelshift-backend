package com.wheelshiftpro.service;

import com.wheelshiftpro.entity.StorageLocation;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.repository.StorageLocationRepository;

/**
 * The single place that maintains {@code storage_locations.current_car_count} / {@code current_motorcycle_count}.
 *
 * <p>A vehicle occupies a slot at its storage location while it is in stock: every status except {@code SOLD}
 * (and, for motorcycles, {@code EXPORTED}). Every path that changes a vehicle's location or whether it is in
 * stock (create, move, delete, sale, sale delete, motorcycle status change to/from EXPORTED) goes through
 * {@link #occupy} and {@link #release}, so the counts always equal the in-stock vehicles per location. There
 * are no database triggers (V20 dropped them).
 */
public final class StorageLocationOccupancy {

    private StorageLocationOccupancy() {
    }

    /** True while a car counts against its location's capacity. */
    public static boolean occupiesSlot(CarStatus status) {
        return status != CarStatus.SOLD;
    }

    /** True while a motorcycle counts against its location's capacity. */
    public static boolean occupiesSlot(MotorcycleStatus status) {
        return status != MotorcycleStatus.SOLD && status != MotorcycleStatus.EXPORTED;
    }

    /**
     * Takes one slot at {@code location} for a vehicle of {@code type}; does nothing for a null location.
     *
     * @throws BusinessException 409 {@code LOCATION_FULL} when the location has no free slot
     */
    public static void occupy(StorageLocationRepository repository, StorageLocation location, VehicleType type) {
        if (location == null) {
            return;
        }
        if (!location.hasCapacity()) {
            throw new BusinessException("Storage location has reached maximum capacity", "LOCATION_FULL");
        }
        if (type == VehicleType.MOTORCYCLE) {
            location.setCurrentMotorcycleCount(location.getCurrentMotorcycleCount() + 1);
        } else {
            location.setCurrentCarCount(location.getCurrentCarCount() + 1);
        }
        repository.save(location);
    }

    /** Frees one slot at {@code location} (never below zero); does nothing for a null location. */
    public static void release(StorageLocationRepository repository, StorageLocation location, VehicleType type) {
        if (location == null) {
            return;
        }
        if (type == VehicleType.MOTORCYCLE) {
            location.setCurrentMotorcycleCount(Math.max(0, location.getCurrentMotorcycleCount() - 1));
        } else {
            location.setCurrentCarCount(Math.max(0, location.getCurrentCarCount() - 1));
        }
        repository.save(location);
    }
}
