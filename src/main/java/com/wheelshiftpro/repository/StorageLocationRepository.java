package com.wheelshiftpro.repository;

import com.wheelshiftpro.entity.StorageLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository interface for StorageLocation entity.
 */
@Repository
public interface StorageLocationRepository extends JpaRepository<StorageLocation, Long>, JpaSpecificationExecutor<StorageLocation> {

    /**
     * Find storage locations with available capacity.
     */
    @Query("SELECT sl FROM StorageLocation sl WHERE (sl.currentCarCount + sl.currentMotorcycleCount) < sl.totalCapacity")
    List<StorageLocation> findAvailableLocations();

    /**
     * Find storage locations by name containing (case-insensitive).
     */
    List<StorageLocation> findByNameContainingIgnoreCase(String name);

    /**
     * Check if location exists by name.
     */
    boolean existsByName(String name);

    /**
     * Check if another location exists with the same name, excluding the given ID.
     */
    boolean existsByNameAndIdNot(String name, Long id);

    /**
     * Get locations ordered by available capacity descending.
     */
    @Query("SELECT sl FROM StorageLocation sl ORDER BY (sl.totalCapacity - sl.currentCarCount - sl.currentMotorcycleCount) DESC")
    List<StorageLocation> findAllOrderByAvailableCapacityDesc();

    // ── Atomic slot counting (StorageLocationOccupancy) ─────────────────────────
    // Each statement reads and writes the row in one step, so concurrent requests never lose an update, and the
    // capacity check happens in the same statement as the increment. They return the number of rows changed.

    /** Takes a car slot if the location has room; 0 when it is full. */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE storage_locations SET current_car_count = current_car_count + 1 "
            + "WHERE id = :id AND current_car_count + current_motorcycle_count < total_capacity", nativeQuery = true)
    int occupyCarSlot(@Param("id") Long id);

    /** Takes a motorcycle slot if the location has room; 0 when it is full. */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE storage_locations SET current_motorcycle_count = current_motorcycle_count + 1 "
            + "WHERE id = :id AND current_car_count + current_motorcycle_count < total_capacity", nativeQuery = true)
    int occupyMotorcycleSlot(@Param("id") Long id);

    /** Frees a car slot (never below zero). */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE storage_locations SET current_car_count = current_car_count - 1 "
            + "WHERE id = :id AND current_car_count > 0", nativeQuery = true)
    int releaseCarSlot(@Param("id") Long id);

    /** Frees a motorcycle slot (never below zero). */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE storage_locations SET current_motorcycle_count = current_motorcycle_count - 1 "
            + "WHERE id = :id AND current_motorcycle_count > 0", nativeQuery = true)
    int releaseMotorcycleSlot(@Param("id") Long id);

    /**
     * Records the capacity level last alerted for (null = below the threshold again) in its own read-write
     * transaction; the capacity scheduler reads in a read-only one.
     */
    @Modifying
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    @Query("UPDATE StorageLocation l SET l.lastCapacityAlertLevel = :level, l.lastCapacityAlertAt = :at WHERE l.id = :id")
    int recordCapacityAlert(@Param("id") Long id,
                            @Param("level") com.wheelshiftpro.enums.CapacityAlertLevel level,
                            @Param("at") java.time.LocalDateTime at);
}
