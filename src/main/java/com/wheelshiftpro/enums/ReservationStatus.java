package com.wheelshiftpro.enums;

/**
 * Enum representing the status of a reservation.
 *
 * <p>PENDING and CONFIRMED are <i>active</i> (they hold the vehicle). FULFILLED means a sale of the vehicle
 * consumed the reservation; it is terminal like EXPIRED and CANCELLED, except that deleting the sale sets it
 * to CANCELLED so the vehicle can be reserved again.
 */
public enum ReservationStatus {
    PENDING,
    CONFIRMED,
    /** Converted into a sale; terminal. */
    FULFILLED,
    EXPIRED,
    CANCELLED;

    /** PENDING or CONFIRMED: the reservation still holds the vehicle. */
    public boolean isActive() {
        return this == PENDING || this == CONFIRMED;
    }
}
