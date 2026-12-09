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
 *
 * <p>The counts are written only by atomic SQL ({@link StorageLocationRepository#occupyCarSlot} and friends); the
 * entity maps them {@code updatable = false}, so saving a location never overwrites a concurrent change.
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
     * The database row changes in one conditional statement (capacity check + increment), so two concurrent
     * requests cannot both take the last slot or lose each other's update. The entity is updated to match.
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
        int changed = type == VehicleType.MOTORCYCLE
                ? repository.occupyMotorcycleSlot(location.getId())
                : repository.occupyCarSlot(location.getId());
        if (changed == 0) {
            // Another request took the last slot after this one read the location
            throw new BusinessException("Storage location has reached maximum capacity", "LOCATION_FULL");
        }
        if (type == VehicleType.MOTORCYCLE) {
            location.setCurrentMotorcycleCount(location.getCurrentMotorcycleCount() + 1);
        } else {
            location.setCurrentCarCount(location.getCurrentCarCount() + 1);
        }
    }

    /** Frees one slot at {@code location} (never below zero); does nothing for a null location. */
    public static void release(StorageLocationRepository repository, StorageLocation location, VehicleType type) {
        if (location == null) {
            return;
        }
        if (type == VehicleType.MOTORCYCLE) {
            repository.releaseMotorcycleSlot(location.getId());
            location.setCurrentMotorcycleCount(Math.max(0, location.getCurrentMotorcycleCount() - 1));
        } else {
            repository.releaseCarSlot(location.getId());
            location.setCurrentCarCount(Math.max(0, location.getCurrentCarCount() - 1));
        }
    }
}
