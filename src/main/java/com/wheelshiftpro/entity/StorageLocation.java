package com.wheelshiftpro.entity;

import java.time.LocalDateTime;
import com.wheelshiftpro.enums.CapacityAlertLevel;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Entity representing a physical storage location for vehicles.
 * Manages capacity tracking and vehicle assignments.
 */
@Entity
@Table(name = "storage_locations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StorageLocation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Location name is required")
    @Size(max = 128, message = "Name must not exceed 128 characters")
    @Column(name = "name", length = 128, nullable = false)
    private String name;

    @NotBlank(message = "Address is required")
    @Size(max = 256, message = "Address must not exceed 256 characters")
    @Column(name = "address", length = 256, nullable = false)
    private String address;

    @Column(name = "location_image_id", length = 64)
    private String locationImageId;

    @Size(max = 64, message = "Contact person must not exceed 64 characters")
    @Column(name = "contact_person", length = 64)
    private String contactPerson;

    @Size(max = 32, message = "Contact number must not exceed 32 characters")
    @Column(name = "contact_number", length = 32)
    private String contactNumber;

    @NotNull(message = "Total capacity is required")
    @Min(value = 1, message = "Total capacity must be at least 1")
    @Column(name = "total_capacity", nullable = false)
    private Integer totalCapacity;

    /**
     * Maintained only by {@code StorageLocationOccupancy} through atomic SQL ({@code updatable = false}): an entity
     * save never writes a count, so concurrent moves and sales cannot overwrite each other's changes.
     */
    @Min(value = 0, message = "Current car count cannot be negative")
    @Column(name = "current_car_count", nullable = false, updatable = false)
    @Builder.Default
    private Integer currentCarCount = 0;

    @Min(value = 0, message = "Current motorcycle count cannot be negative")
    @Column(name = "current_motorcycle_count", nullable = false, updatable = false)
    @Builder.Default
    private Integer currentMotorcycleCount = 0;

    /** The capacity level the managers were last alerted for; NULL once the location drops below 80 %. */
    @Enumerated(EnumType.STRING)
    @Column(name = "last_capacity_alert_level", length = 20)
    private CapacityAlertLevel lastCapacityAlertLevel;

    /** When that alert was sent. */
    @Column(name = "last_capacity_alert_at")
    private LocalDateTime lastCapacityAlertAt;

    public Integer getCurrentVehicleCount() {
        return currentCarCount + currentMotorcycleCount;
    }

    @OneToMany(mappedBy = "storageLocation", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Car> cars = new ArrayList<>();

    @OneToMany(mappedBy = "storageLocation", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Motorcycle> motorcycles = new ArrayList<>();

    /**
     * Checks if the location has available capacity.
     * 
     * @return true if there is space available, false otherwise
     */
    public boolean hasCapacity() {
        return getCurrentVehicleCount() < totalCapacity;
    }

    /**
     * Gets the available capacity.
     *
     * @return number of available slots
     */
    public Integer getAvailableCapacity() {
        return totalCapacity - getCurrentVehicleCount();
    }
}
